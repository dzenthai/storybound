package dev.dzenthai.storybound.client.menu;

/** A fixed reading canvas, independent of Minecraft's HUD scale; {@code width} and {@code height} are its size. */
public record BookViewport(double scale, double x, double y, int width, int height) {
    /** The documents' canvas. */
    public static final int WIDTH = 640;
    public static final int HEIGHT = 400;
    /**
     * The Adventure Menu's canvas where a book pixel is under 2 window pixels: the book fills 630 x 384 of it, 1.5
     * units per pixel of the 420 x 256 book, the scale nearest to {@link #textUnit}'s 1.625 with which the book is a
     * whole number of units both ways. Larger windows size the canvas by {@link #textUnit}.
     */
    public static final int MENU_WIDTH = 698;
    public static final int MENU_HEIGHT = 400;
    /**
     * How much of the window the documents and the Adventure Menu's book take at most, so the world stays in sight
     * around them: one scale for all of them.
     */
    public static final double FILL_HEIGHT = 0.8;
    public static final double FILL_WIDTH = 0.9;

    /** A viewport on the documents' canvas. */
    public BookViewport(double scale, double x, double y) {
        this(scale, x, y, WIDTH, HEIGHT);
    }

    public static BookViewport fit(int framebufferWidth, int framebufferHeight, double guiScale) {
        return fit(framebufferWidth, framebufferHeight, guiScale, WIDTH, HEIGHT);
    }

    /**
     * The documents' canvas for a sheet of {@code width × height} drawn at its middle, one texture pixel to a canvas
     * unit: each pixel of it is a whole number of window pixels (the largest with which the sheet takes at most
     * {@link #FILL_HEIGHT} of the window's height and {@link #FILL_WIDTH} of its width) and the sheet starts on a
     * window pixel. Where that would be one window pixel to a texture pixel (a small window), the sheet fills that much
     * by any factor instead, so its text stays readable.
     */
    public static BookViewport document(int framebufferWidth, int framebufferHeight, double guiScale, int width, int height) {
        double physicalScale = documentPixel(framebufferWidth, framebufferHeight, width, height);
        double sheetLeft = Math.floor((framebufferWidth - width * physicalScale) / 2);
        double sheetTop = Math.floor((framebufferHeight - height * physicalScale) / 2);
        // The sheet sits at the canvas' middle, as the screen places it: (WIDTH - width) / 2 whole units in.
        double canvasLeft = sheetLeft - (WIDTH - width) / 2 * physicalScale;
        double canvasTop = sheetTop - (HEIGHT - height) / 2 * physicalScale;
        return new BookViewport(physicalScale / guiScale, canvasLeft / guiScale, canvasTop / guiScale, WIDTH, HEIGHT);
    }

    /** Window pixels to a pixel of a document's {@code width × height} sheet, as {@link #document} places it. */
    private static double documentPixel(int framebufferWidth, int framebufferHeight, int width, int height) {
        double fitting = Math.min(FILL_HEIGHT * framebufferHeight / height, FILL_WIDTH * framebufferWidth / width);
        return Math.floor(fitting) >= 2 ? Math.floor(fitting) : fitting;
    }

    /**
     * A unit of a book document's text in pixels of its {@code width × height} sheet, so the book read as an item has
     * the Adventure Menu's text: the menu's {@link #textUnit} for the window pixels {@link #document} gives a sheet
     * pixel, 2/3 at 3 window pixels a pixel. 1 where the sheet's pixels are not whole or under 2 window pixels, or no
     * unit fits.
     */
    public static double bookText(int framebufferWidth, int framebufferHeight, int width, int height) {
        double perPixel = documentPixel(framebufferWidth, framebufferHeight, width, height);
        if (perPixel != Math.floor(perPixel)) {
            return 1;
        }
        int perUnit = textUnit((int) perPixel, width, height);
        return perUnit > 0 ? perUnit / perPixel : 1;
    }

    private static BookViewport fit(int framebufferWidth, int framebufferHeight, double guiScale, int width, int height) {
        double physicalScale = 0.94 * Math.min(framebufferWidth / (double) width, framebufferHeight / (double) height);
        return new BookViewport(physicalScale / guiScale,
                (framebufferWidth - width * physicalScale) / (2 * guiScale),
                (framebufferHeight - height * physicalScale) / (2 * guiScale), width, height);
    }

    /**
     * The journal's canvas: like {@link #fit}, but sized so that the book texture ({@code textureWidth ×
     * textureHeight} pixels, drawn over {@code book} on the canvas) shows each of its pixels as a whole ratio of window
     * pixels (2, 1, 1/2...),
     * the largest with which the canvas fits the window and the book takes at most {@link #FILL_HEIGHT} of its height
     * and {@link #FILL_WIDTH} of its width, as the documents do, and so that the book starts on a window pixel.
     * Stretched by any other factor, neighbouring texture pixels come out a window pixel wider or narrower than each
     * other, which bends the drawn grid. Text keeps the canvas: its size follows the book's, as before.
     */
    private record Candidate(int canvasWidth, int canvasHeight, JournalLayout book, double physicalScale) {}

    public static BookViewport wholePixels(int framebufferWidth, int framebufferHeight, double guiScale, int textureWidth,
                                           int textureHeight, JournalLayout book) {
        Candidate chosen = null;
        for (int times = 8; times >= 1 && chosen == null; times--) {
            Candidate next = candidate(times, textureWidth, textureHeight, book);
            if (fits(framebufferWidth, framebufferHeight, next)) {
                chosen = next;
            }
        }
        for (int part = 2; part <= 16 && chosen == null; part++) {
            Candidate next = candidate(1.0 / part, textureWidth, textureHeight, book);
            if (fits(framebufferWidth, framebufferHeight, next)) {
                chosen = next;
            }
        }
        if (chosen == null) {
            return fit(framebufferWidth, framebufferHeight, guiScale, MENU_WIDTH, MENU_HEIGHT);
        }
        double physicalScale = chosen.physicalScale();
        JournalLayout layout = chosen.book();
        double bookLeft = Math.floor((framebufferWidth - layout.width() * physicalScale) / 2);
        double bookTop = Math.floor((framebufferHeight - layout.height() * physicalScale) / 2);
        return new BookViewport(physicalScale / guiScale, (bookLeft - layout.x() * physicalScale) / guiScale,
                (bookTop - layout.y() * physicalScale) / guiScale, chosen.canvasWidth(), chosen.canvasHeight());
    }

    private static Candidate candidate(double perTexturePixel, int textureWidth, int textureHeight, JournalLayout baseBook) {
        int canvasWidth = MENU_WIDTH;
        int canvasHeight = MENU_HEIGHT;
        JournalLayout layout = baseBook;
        int perUnit = perTexturePixel >= 2 && perTexturePixel == Math.floor(perTexturePixel)
                ? textUnit((int) perTexturePixel, textureWidth, textureHeight) : 0;
        if (perUnit > 0) {
            // A canvas around a book of the texture's size × perTexturePixel / perUnit units, with the same margins.
            int bookWidth = textureWidth * (int) perTexturePixel / perUnit;
            int bookHeight = textureHeight * (int) perTexturePixel / perUnit;
            canvasWidth = bookWidth + MENU_WIDTH - baseBook.width();
            canvasHeight = bookHeight + MENU_HEIGHT - baseBook.height();
            layout = JournalLayout.fit(canvasWidth, canvasHeight);
        }
        double physicalScale = perTexturePixel * textureWidth / layout.width();
        return new Candidate(canvasWidth, canvasHeight, layout, physicalScale);
    }

    /**
     * How many window pixels a unit of the menu's canvas is, so the text, drawn in units, has whole pixels too: the
     * whole number nearest to 1.625 units a book pixel with which the book is a whole number of units both ways. 2 at 3
     * window pixels a book pixel (1.5 units to it), 2 at 4 (2), 4 at 6 (1.5). 0 where a book pixel is under 2 window
     * pixels: there the canvas stays.
     */
    static int textUnit(int perTexturePixel, int textureWidth, int textureHeight) {
        if (perTexturePixel < 2) {
            return 0;
        }
        int best = 0;
        for (int perUnit = 1; perUnit <= perTexturePixel; perUnit++) {
            if (textureWidth * perTexturePixel % perUnit != 0 || textureHeight * perTexturePixel % perUnit != 0) {
                continue;
            }
            if (best == 0 || Math.abs(perTexturePixel / (double) perUnit - 1.625) < Math.abs(perTexturePixel / (double) best - 1.625)) {
                best = perUnit;
            }
        }
        return best;
    }

    private static boolean fits(int framebufferWidth, int framebufferHeight, Candidate candidate) {
        double physicalScale = candidate.physicalScale();
        JournalLayout book = candidate.book();
        return candidate.canvasWidth() * physicalScale <= framebufferWidth
                && candidate.canvasHeight() * physicalScale <= framebufferHeight
                && book.width() * physicalScale <= FILL_WIDTH * framebufferWidth
                && book.height() * physicalScale <= FILL_HEIGHT * framebufferHeight;
    }

    public double toGuiX(double value) { return x + value * scale; }
    public double toGuiY(double value) { return y + value * scale; }
    public double toBookX(double value) { return (value - x) / scale; }
    public double toBookY(double value) { return (value - y) / scale; }
}
