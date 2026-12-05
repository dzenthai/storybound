package dev.dzenthai.storybound.client.dev;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.client.ScrollBar;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/** Layout, colours, texts and drawing shared by the dev mode screen and its views. */
final class DevUi {
    static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    static final int LEFT_PANEL_W = 148;
    /**
     * The inspector's width, by the screen's (the left panel stays as it was): about a third of it, never narrower than
     * before (220) nor wider than 320. Set by {@link #fitPanels} whenever the dev mode screen is laid out.
     */
    static int RIGHT_PANEL_W = 220;

    static void fitPanels(int screenWidth) {
        RIGHT_PANEL_W = Math.max(220, Math.min(320, Math.round(screenWidth * 0.31f)));
    }

    /** The top bar's height: its band, the buttons in it with three pixels above and below, then its bronze line. */
    static final int TOP_BAR_H = 26;
    /** Where the top bar's buttons stand: in the middle of the band above its line. */
    static final int TOP_BUTTON_Y = 3;

    // The editor's colours, the palette's (UiPalette) gold side, as the mod's first editor: panels, windows and the
    // canvas one warm dark (CHARCOAL), parted by bronze lines (OCHRE_DARK), plain under the words ({@link #field});
    // windows with a glint along their top and left inside the rim and a hard shadow ({@link #window}). The top bar and
    // windows' headers in the buttons' dark over one bronze line ({@link #bar}, {@link #header}). Bronze for some
    // elements only: the form's save ({@link #plate}, the others dark plates); the selected thing. Fields the darkest, set into the ground
    // ({@link #input}). Labels light gold (PAPER_SHADE), quieter words ochre; red only for problems.
    static final int BACKGROUND = 0xFF1A140F;
    static final int BAR = 0xFF775025;
    /** The ground of panels, windows and the canvas: charcoal. */
    static final int PANEL = 0xFF1A140F;
    /** The bronze line round panels, windows and buttons. */
    static final int PANEL_EDGE = 0xFF775025;
    /** The ground's glint, inside a window's rim; a button at rest. */
    static final int PANEL_GLINT = 0xFF2A1E15;
    /** A field's inside: the darkest, set into the ground. */
    static final int FIELD = 0xFF0C0C0C;
    static final int ROW_SELECTED = 0xFF775025;
    /** Under the pointer: a step lighter than the ground. */
    static final int ROW_HOVER = 0xFF3A2A1C;
    static final int CARD = 0xFF1A140F;
    static final int CARD_EDGE = 0xFF775025;
    /** A scroll bar's recessed trough: clearly darker than its bronze thumb at rest. */
    static final int SCROLL_TRACK = 0xAA2B2118;
    /** The canvas's grid: the edges' bronze, half opaque, the lines one screen pixel thin. */
    static final int GRID_LINE = 0x80775025;
    static final int DARK_TEXT = 0xFF1A140F;
    /** The bronze's tones, as the headings' bands: bright, lit, itself, in shade. */
    static final int BAND_LIGHT = 0xFFE1B34D;
    static final int BAND = 0xFFB08031;
    static final int BAND_DEEP = 0xFF775025;
    static final int BAND_DARK = 0xFF3A2A1C;
    /** The warm dark outline round the gold, as the banners' (INK). */
    static final int OUTLINE = 0xFF483020;
    static final int ACCENT = 0xFFE1B34D;
    static final int TEXT = 0xFFF5DFB2;
    static final int LABEL = 0xFFE6C68C;
    static final int MUTED = 0xFFB08031;
    /** Half way between the ochre and the dark ochre. */
    static final int HINT = 0xFF8C6A35;
    static final int DETAIL = 0xFF92AACC;
    static final int OK = 0xFFA5B574;
    static final int GOOD = 0xFFA5B574;
    static final int WARN = 0xFFFFE08A;
    static final int BAD = 0xFFD9785A;
    static final int ERROR = 0xFFD9785A;
    static final int LINK = 0xFF92AACC;
    static final int NEUTRAL = 0xFFB2B4B6;

    private DevUi() {}

    /** A dev mode text: the key {@code storybound.dev.<key>}. */
    static Component text(String key, Object... args) {
        return Component.translatable("storybound.dev." + key, args);
    }

    static String str(String key, Object... args) {
        return text(key, args).getString();
    }

    static String yesNo(boolean value) {
        return str(value ? "yes" : "no");
    }

    /** The mouse on the GUI, for what is drawn without being handed it. */
    static double mouseX() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.mouseHandler.xpos() * minecraft.getWindow().getGuiScaledWidth() / minecraft.getWindow().getScreenWidth();
    }

    static double mouseY() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.mouseHandler.ypos() * minecraft.getWindow().getGuiScaledHeight() / minecraft.getWindow().getScreenHeight();
    }

    /** A list's scroll bar in the editor's colours: the track faint, the thumb bronze, gold while held or pointed at. */
    static void scrollBar(GuiGraphics graphics, ScrollBar bar) {
        bar.render(graphics, mouseX(), mouseY(), SCROLL_TRACK, CARD_EDGE, ACCENT);
    }

    static boolean inside(double x, double y, int left, int top, int width, int height) {
        return x >= left && x < left + width && y >= top && y < top + height;
    }

    /** A type id or a short one ({@code quest} is {@code storybound:quest}); null when it is not an id. */
    static @Nullable ResourceLocation normalizeType(String raw) {
        String lower = raw.toLowerCase(Locale.ROOT);
        return lower.contains(":") ? ResourceLocation.tryParse(lower) : Storybound.id(lower);
    }

    /** Our namespace left out, as authors usually write ids. */
    static String shortId(String raw) {
        return raw.startsWith("storybound:") ? raw.substring("storybound:".length()) : raw;
    }

    /** {@code trial_chambers} → {@code Trial Chambers}, for registry entries without a translation. */
    static String humanize(String path) {
        StringBuilder out = new StringBuilder();
        for (String part : path.split("[_/]")) {
            if (!part.isEmpty()) {
                if (!out.isEmpty()) {
                    out.append(' ');
                }
                out.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
            }
        }
        return out.isEmpty() ? path : out.toString();
    }

    static void sidePanel(GuiGraphics graphics, int left, int right, int bottom, boolean edgeOnRight) {
        field(graphics, left, TOP_BAR_H, right - left, bottom - TOP_BAR_H);
        // Under the top bar's gold, as inside the icons' frame: a dark rim, then the glint.
        graphics.fill(left, TOP_BAR_H, right, TOP_BAR_H + 1, FIELD);
        graphics.fill(left, TOP_BAR_H + 1, right, TOP_BAR_H + 2, PANEL_GLINT);
        int edge = edgeOnRight ? right - 1 : left;
        graphics.fill(edge, TOP_BAR_H, edge + 1, bottom, PANEL_EDGE);
    }

    /** A clickable row of a side panel's list. */
    static void listRow(GuiGraphics graphics, Font font, String label, int y, boolean selected, boolean hover) {
        int background = selected ? ROW_SELECTED : hover ? ROW_HOVER : 0;
        if (background != 0) {
            graphics.fill(4, y, LEFT_PANEL_W - 4, y + 18, background);
        }
        int color = selected ? WARN : hover ? TEXT : LABEL;
        graphics.drawString(font, font.plainSubstrByWidth(label, LEFT_PANEL_W - 16), 8, y + 5, color, false);
    }

    /** {@code color} laid over {@code under} at {@code amount} (0 to 1), opaque: for dimmed and glowing shapes. */
    static int blend(int color, int under, float amount) {
        int r = Math.round(((under >> 16) & 255) + (((color >> 16) & 255) - ((under >> 16) & 255)) * amount);
        int g = Math.round(((under >> 8) & 255) + (((color >> 8) & 255) - ((under >> 8) & 255)) * amount);
        int b = Math.round((under & 255) + ((color & 255) - (under & 255)) * amount);
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    /** A cell of the canvas grid, in canvas units. */
    static final int GRID = 24;
    /** Where nodes snap to: a line of the grid or the middle of a cell. */
    static final int SNAP = GRID / 2;

    /** A canvas position on the snap grid. */
    static int snap(double value) {
        return (int) Math.round(value / SNAP) * SNAP;
    }

    /** A cell of the grid drawn on the canvas: four of the layout's cells. */
    static final int GRID_CELL = 4 * GRID;

    /**
     * The canvas grid over the canvas ({@code left, top, right, bottom} on the screen), its lines one of the screen's
     * own pixels wide at every zoom. A line at canvas {@code x} sits on the screen pixel where the canvas puts
     * {@code x}, so a snapped card's frame stays on it. Every second line goes while the cells would be under 16
     * pixels. The origin's axes, in {@code axis}, two of the screen's pixels wide.
     */
    static void grid(GuiGraphics graphics, int left, int top, int right, int bottom, double panX, double panY, float zoom,
                     int color, int axis) {
        double guiScale = net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScale();
        int step = GRID_CELL;
        while (step * zoom < 16) {
            step *= 2;
        }
        double originX = (left + panX) * guiScale;
        double originY = (top + panY) * guiScale;
        double unit = zoom * guiScale;
        int pixelLeft = (int) Math.floor(left * guiScale);
        int pixelTop = (int) Math.floor(top * guiScale);
        int pixelRight = (int) Math.ceil(right * guiScale);
        int pixelBottom = (int) Math.ceil(bottom * guiScale);
        graphics.pose().pushPose();
        graphics.pose().scale((float) (1 / guiScale), (float) (1 / guiScale), 1);
        long first = (long) Math.floor((pixelLeft - originX) / unit / step);
        long last = (long) Math.ceil((pixelRight - originX) / unit / step);
        for (long i = first; i <= last; i++) {
            int x = (int) Math.floor(originX + i * step * unit);
            graphics.fill(x, pixelTop, x + 1, pixelBottom, color);
        }
        first = (long) Math.floor((pixelTop - originY) / unit / step);
        last = (long) Math.ceil((pixelBottom - originY) / unit / step);
        for (long i = first; i <= last; i++) {
            int y = (int) Math.floor(originY + i * step * unit);
            graphics.fill(pixelLeft, y, pixelRight, y + 1, color);
        }
        int axisX = (int) Math.floor(originX);
        int axisY = (int) Math.floor(originY);
        graphics.fill(axisX, pixelTop, axisX + 2, pixelBottom, axis);
        graphics.fill(pixelLeft, axisY, pixelRight, axisY + 2, axis);
        graphics.pose().popPose();
    }

    static void horizontal(GuiGraphics graphics, int x1, int x2, int y, int color) {
        graphics.fill(Math.min(x1, x2), y, Math.max(x1, x2) + 1, y + 2, color);
    }

    static void vertical(GuiGraphics graphics, int x, int y1, int y2, int color) {
        graphics.fill(x, Math.min(y1, y2), x + 2, Math.max(y1, y2) + 1, color);
    }

    /**
     * A frame one pixel wide inside the box.
     */
    static void frame(GuiGraphics graphics, int x, int y, int width, int height, int color) {
        graphics.fill(x, y, x + width, y + 1, color);
        graphics.fill(x, y + height - 1, x + width, y + height, color);
        graphics.fill(x, y + 1, x + 1, y + height - 1, color);
        graphics.fill(x + width - 1, y + 1, x + width, y + height - 1, color);
    }

    private static void pixel(GuiGraphics graphics, int x, int y, int color) {
        graphics.fill(x, y, x + 1, y + 1, color);
    }

    /** A side panel's ground: charcoal, plain, so what is written on it reads calmly. */
    static void field(GuiGraphics graphics, int x, int y, int width, int height) {
        graphics.fill(x, y, x + width, y + height, PANEL);
    }

    /**
     * A window's or a menu's ground: charcoal in a bronze rim, a glint a step lighter along its top and its left inside
     * the rim, and a hard shadow two pixels down and right, so it lies over what is under it.
     */
    static void window(GuiGraphics graphics, int x, int y, int width, int height) {
        graphics.fill(x + 2, y + height, x + width + 2, y + height + 2, WINDOW_SHADOW);
        graphics.fill(x + width, y + 2, x + width + 2, y + height, WINDOW_SHADOW);
        graphics.fill(x, y, x + width, y + height, PANEL);
        frame(graphics, x, y, width, height, PANEL_EDGE);
        graphics.fill(x + 1, y + 1, x + width - 1, y + 2, PANEL_GLINT);
        graphics.fill(x + 1, y + 2, x + 2, y + height - 1, PANEL_GLINT);
    }

    /** A window's shadow: black, see-through. */
    private static final int WINDOW_SHADOW = 0x66000000;

    /**
     * The top bar's band, in its buttons' own dark: their plate's brown under a line of their glint, over one bronze
     * line (its last row); the buttons on it stand out by their bronze rims.
     */
    static void bar(GuiGraphics graphics, int x, int y, int width, int height) {
        graphics.fill(x, y, x + width, y + height, PANEL_GLINT);
        graphics.fill(x, y, x + width, y + 1, BAND_DARK);
        graphics.fill(x, y + height - 1, x + width, y + height, PANEL_EDGE);
    }

    /**
     * A window's header, the top {@code height} rows of the window at {@code x, y}: the top bar's band inside the
     * window's rim, its last row a bronze line across the window.
     */
    static void header(GuiGraphics graphics, int x, int y, int width, int height) {
        graphics.fill(x + 1, y + 1, x + width - 1, y + height - 1, PANEL_GLINT);
        graphics.fill(x + 1, y + 1, x + width - 1, y + 2, BAND_DARK);
        graphics.fill(x, y + height - 1, x + width, y + height, PANEL_EDGE);
    }

    /**
     * A button, as the icons' field in small: a plate in a bronze rim, a glint along its top and left, a shade along
     * its bottom and right; plain, so that a row of them reads as one set. Dark (the dark palette's browns), a step
     * lighter under the pointer; a {@code primary} one (a form's save) bronze, its rim gold under the pointer. One that
     * cannot be pressed is the ground, flat.
     */
    static void plate(GuiGraphics graphics, int x, int y, int width, int height, boolean active, boolean hover,
            boolean primary) {
        if (!active) {
            graphics.fill(x, y, x + width, y + height, PANEL);
            frame(graphics, x, y, width, height, PANEL_EDGE);
            return;
        }
        int fill = primary ? BAND_DEEP : hover ? BAND_DARK : PANEL_GLINT;
        int glint = primary ? BAND : hover ? OUTLINE : BAND_DARK;
        int shade = primary ? BAND_DARK : hover ? PANEL_GLINT : PANEL;
        graphics.fill(x, y, x + width, y + height, fill);
        graphics.fill(x + 1, y + height - 2, x + width - 1, y + height - 1, shade);
        graphics.fill(x + width - 2, y + 1, x + width - 1, y + height - 1, shade);
        graphics.fill(x + 1, y + 1, x + width - 1, y + 2, glint);
        graphics.fill(x + 1, y + 2, x + 2, y + height - 2, glint);
        frame(graphics, x, y, width, height, primary && hover ? ACCENT : PANEL_EDGE);
    }

    static void plate(GuiGraphics graphics, int x, int y, int width, int height, boolean active, boolean hover) {
        plate(graphics, x, y, width, height, active, hover, false);
    }

    /**
     * A field: typed words, or a value picked from a list. Set into the ground: the darkest in a rim of the ground's
     * glint, the rim gold while it is focused or pointed at. One that cannot be changed is the ground, flat.
     */
    static void input(GuiGraphics graphics, int x, int y, int width, int height, boolean active, boolean lit) {
        graphics.fill(x, y, x + width, y + height, active ? FIELD : PANEL);
        frame(graphics, x, y, width, height, lit ? ACCENT : PANEL_GLINT);
    }



    private static final String[] FRAME_TOP_LEFT = {
            "..GGGGLL", ".GGOOOOO", "GGOGOGGG", "GOGOGG..", "GOOGG...", "GOGG....", "LOG.....", "LOG....."};
    private static final String[] FRAME_TOP_RIGHT = {
            "LLLLMM..", "OOOOOMM.", "LMMOMOMM", "..MMOMOM", "...MMOOM", "....MMOM", ".....MOM", ".....MOM"};
    private static final String[] FRAME_BOTTOM_LEFT = {
            "LOL.....", "LOM.....", "LOMM....", "LOOMM...", "MOMOMM..", "MMOMOMMM", ".MMOOOOO", "..MMMMMM"};
    private static final String[] FRAME_BOTTOM_RIGHT = {
            ".....MOM", ".....MOM", "....MMOM", "...MMOOC", "..MMOCOC", "MMMOCOCC", "OOOOOCC.", "MMMCCC.."};

    private static void corner(GuiGraphics graphics, int x, int y, String[] rows) {
        for (int row = 0; row < rows.length; row++) {
            for (int column = 0; column < rows[row].length(); column++) {
                int color = switch (rows[row].charAt(column)) {
                    case 'G' -> StoryCards.GOLD_GLINT;
                    case 'L' -> StoryCards.GOLD_LIGHT;
                    case 'M' -> StoryCards.GOLD;
                    case 'O' -> OUTLINE;
                    case 'C' -> StoryCards.OCHRE;
                    default -> 0;
                };
                if (color != 0) {
                    pixel(graphics, x + column, y + row, color);
                }
            }
        }
    }

    /**
     * The round button that hides the side panel, centred on the panel's edge ({@code cx}). Small enough to stay off
     * the panel's labels, which start 8 pixels in.
     */
    static void collapseButton(GuiGraphics graphics, int cx, int cy, int mouseX, int mouseY) {
        int r = COLLAPSE_R;
        boolean hover = onCollapseButton(mouseX, mouseY, cx, cy);
        int border = hover ? ACCENT : CARD_EDGE;
        int fill = hover ? ROW_HOVER : BACKGROUND;
        int icon = hover ? TEXT : MUTED;
        graphics.pose().pushPose();
        // Over a quest's page and its shade on the map (200): half of it stands on the map, and it belongs to the
        // inspector, which stays lit; under the windows (250) and the menus (300).
        graphics.pose().translate(0, 0, 220);
        disc(graphics, cx, cy, r, border);
        disc(graphics, cx, cy, r - 1, fill);
        // ">>" in two small chevrons.
        for (int i = -2; i <= 2; i++) {
            int offset = 2 - Math.abs(i);
            graphics.fill(cx - 3 + offset, cy + i, cx - 2 + offset, cy + i + 1, icon);
            graphics.fill(cx + offset, cy + i, cx + 1 + offset, cy + i + 1, icon);
        }
        graphics.pose().popPose();
    }

    static boolean onCollapseButton(double mouseX, double mouseY, int cx, int cy) {
        double dx = mouseX - cx;
        double dy = mouseY - cy;
        // A little larger than drawn, so a small button is still easy to hit.
        return dx * dx + dy * dy <= (COLLAPSE_R + 2) * (COLLAPSE_R + 2);
    }

    private static final int COLLAPSE_R = 7;

    private static void disc(GuiGraphics graphics, int cx, int cy, int r, int color) {
        for (int y = -r; y <= r; y++) {
            int half = (int) Math.floor(Math.sqrt(r * r - y * y));
            graphics.fill(cx - half, cy + y, cx + half + 1, cy + y + 1, color);
        }
    }
}
