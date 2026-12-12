package dev.dzenthai.storybound.client.menu;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.dzenthai.storybound.client.UiPalette;
import dev.dzenthai.storybound.core.data.ColorCodec;
import dev.dzenthai.storybound.platform.Codecs;

/**
 * Colours of the Adventure Menu and the HUD, from {@code assets/storybound/storybound/menu/theme.json} (a resource pack
 * overrides it).
 */
public record MenuTheme(int title, int ink, int muted, int accent, int unseen, int completed, int failed,
                        int selection, int hover, int divider, int hudBackground, int hudTitle, int hudText) {
    public static final MenuTheme FALLBACK = new MenuTheme(
            // As theme.json, in the mod's palette; muted and the HUD's background are not in it.
            UiPalette.opaque(UiPalette.INK), UiPalette.opaque(UiPalette.INK), 0xFF806747, UiPalette.opaque(UiPalette.DARK_BROWN),
            UiPalette.opaque(UiPalette.OCHRE), UiPalette.opaque(UiPalette.GREEN_DARK), UiPalette.opaque(UiPalette.RED_SHADOW),
            0x60000000 | UiPalette.TAN_LIGHT, 0x30000000 | UiPalette.TAN, UiPalette.opaque(UiPalette.TAN), 0x80000000,
            UiPalette.opaque(UiPalette.GOLD), 0xFFFFFFFF);

    /** {@code "#RRGGBB"} (opaque) or {@code "#AARRGGBB"}. */
    public static final Codec<Integer> COLOR = ColorCodec.CODEC;

    public static final Codec<MenuTheme> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codecs.optionalFieldOf(COLOR, "title", FALLBACK.title).forGetter(MenuTheme::title),
            Codecs.optionalFieldOf(COLOR, "ink", FALLBACK.ink).forGetter(MenuTheme::ink),
            Codecs.optionalFieldOf(COLOR, "muted", FALLBACK.muted).forGetter(MenuTheme::muted),
            Codecs.optionalFieldOf(COLOR, "accent", FALLBACK.accent).forGetter(MenuTheme::accent),
            Codecs.optionalFieldOf(COLOR, "unseen", FALLBACK.unseen).forGetter(MenuTheme::unseen),
            Codecs.optionalFieldOf(COLOR, "completed", FALLBACK.completed).forGetter(MenuTheme::completed),
            Codecs.optionalFieldOf(COLOR, "failed", FALLBACK.failed).forGetter(MenuTheme::failed),
            Codecs.optionalFieldOf(COLOR, "selection", FALLBACK.selection).forGetter(MenuTheme::selection),
            Codecs.optionalFieldOf(COLOR, "hover", FALLBACK.hover).forGetter(MenuTheme::hover),
            Codecs.optionalFieldOf(COLOR, "divider", FALLBACK.divider).forGetter(MenuTheme::divider),
            Codecs.optionalFieldOf(COLOR, "hud_background", FALLBACK.hudBackground).forGetter(MenuTheme::hudBackground),
            Codecs.optionalFieldOf(COLOR, "hud_title", FALLBACK.hudTitle).forGetter(MenuTheme::hudTitle),
            Codecs.optionalFieldOf(COLOR, "hud_text", FALLBACK.hudText).forGetter(MenuTheme::hudText)
    ).apply(instance, MenuTheme::new));
}
