package dev.dzenthai.storybound.core.text;

import net.minecraft.network.chat.Component;

/**
 * The default colours of screen titles the server sends as vanilla title packets: crisp white for both headings and
 * subtitles unless a story gives the words a colour of their own. HUD names and quest titles take {@code hud_title}
 * (gold) and {@code hud_text} (white) from the menu theme.
 */
public final class ScreenTextColors {
    /** Headings: a quest's start title on the screen, a title action's or cutscene cue's title. */
    public static final int HEADING = 0xFFFFFF;
    /** The text: a quest's words under its title, a title action's or cutscene cue's subtitle. */
    public static final int TEXT = 0xFFFFFF;

    private ScreenTextColors() {}

    /** {@code text} in {@code color} wherever it has no colour of its own (a colour written in the story stays). */
    public static Component tinted(Component text, int color) {
        return Component.empty().append(text).withStyle(style -> style.withColor(color));
    }
}
