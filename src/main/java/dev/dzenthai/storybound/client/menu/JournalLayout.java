package dev.dzenthai.storybound.client.menu;

/**
 * Geometry follows the blank book texture; all measurements are GUI pixels, not window pixels. In the 420×256 book the
 * frames' lines are the pixels x 33 and 194 on the left page, 225 and 386 on the right, y 31 and 214. The book is
 * mirrored about its spine (between pixels 209 and 210), so the frames' middle ornaments stand on the pixels 114 and
 * 305, and their side ornaments, halfway down, on x 31–35 and 192–196, 223–227 and 384–388. The index (x 44 up to 185)
 * and the details (x 235 up to 376), 141 book pixels each, are centred on the middle ornaments, so the title's rule and
 * its diamond line up with them, and keep 7 pixels from the side ornaments, their scrollbars (1–3 pixels to the right)
 * clear of them.
 */
public record JournalLayout(int x, int y, int width, int height) {
    public record Rect(int x, int y, int width, int height) {
        public int right() { return x + width; }
        public int bottom() { return y + height; }
    }

    /** The book texture's size in pixels. */
    public static final int BOOK_WIDTH = 420;
    public static final int BOOK_HEIGHT = 256;

    public static JournalLayout fit(int screenWidth, int screenHeight) {
        // Up to four book pixels a unit: the menu's canvas grows with the window so its text keeps whole pixels
        // (BookViewport.textUnit).
        int width = Math.max(1, Math.min(4 * BOOK_WIDTH, Math.min(screenWidth - 48, (screenHeight - 16) * BOOK_WIDTH / BOOK_HEIGHT)));
        int height = Math.max(1, (width * BOOK_HEIGHT + BOOK_WIDTH / 2) / BOOK_WIDTH);
        return new JournalLayout((screenWidth - width) / 2, (screenHeight - height) / 2, width, height);
    }

    /** The left page's column (the index) and the right page's (the details), in book pixels, up to the second. */
    public static final int LEFT_FROM = 44;
    public static final int LEFT_TO = 185;
    public static final int RIGHT_FROM = 235;
    public static final int RIGHT_TO = 376;

    /** A column of the book texture in GUI pixels: {@code px} of its pixels from its left. */
    private int atBookX(int px) {
        return x + width * px / BOOK_WIDTH;
    }

    /** How many GUI pixels a pixel of the book texture is: rules on the pages are drawn in the book's pixels. */
    public double bookPixel() {
        return width / (double) BOOK_WIDTH;
    }

    public Rect content() {
        int left = atBookX(LEFT_FROM);
        int titleClearance = height * 17 / 100 + 32 + (int) Math.ceil(3.0 * bookPixel());
        int top = y + Math.max(height * 26 / 100, titleClearance);
        return new Rect(left, top, atBookX(RIGHT_TO) - left, y + height * 79 / 100 - top);
    }

    public int indexWidth() { return atBookX(LEFT_TO) - content().x(); }
    public int detailLeft() { return atBookX(RIGHT_FROM); }
    public int titleY() { return y + height * 17 / 100; }
    public boolean compact() { return width < 400; }
    /** The dark paper fore-edge, a pixel wide, is texel 400, before the red leather at 401. */
    public int pageEdge() { return atBookX(400); }

    public float bookmarkPixelScale() { return width / (float) BOOK_WIDTH; }

    public Rect bookmark(int index, int count) {
        float pixel = bookmarkPixelScale();
        int slot = Math.max(1, Math.min(26, 168 / Math.max(1, count)));
        int top = y + Math.round((36 + slot * index) * pixel);
        int bottom = y + Math.round((36 + slot * (index + 1) - 2) * pixel);
        return new Rect(pageEdge(), top, Math.max(1, Math.round(32 * pixel)), Math.max(1, bottom - top));
    }
}
