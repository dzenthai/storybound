package dev.dzenthai.storybound.client.dialogue;

import dev.dzenthai.storybound.client.HudChrome;
import dev.dzenthai.storybound.client.StoryboundClient;
import dev.dzenthai.storybound.client.menu.MenuTheme;
import dev.dzenthai.storybound.client.menu.MenuThemes;
import dev.dzenthai.storybound.module.dialogue.ThinkTime;
import java.util.List;
import net.minecraft.Util;
import dev.dzenthai.storybound.platform.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

/** Subtitles of {@code presentation: hud} dialogues (and of bubble lines with no bubble to show), above the hotbar; the player keeps moving. */
public final class DialogueHud {
    private static final int MAX_WIDTH = 300;
    private static final int PADDING = 5;
    private static final int LINE_HEIGHT = 10;
    /** Room for the hotbar, health and the action bar text. */
    private static final int BOTTOM_OFFSET = 72;
    private static final int PROMPT_HEIGHT = 11;
    private static final Component ANSWER_PROMPT = Component.translatable("storybound.dialogue.answer_prompt");
    /**
     * How far above the screen's bottom the subtitles of the talk going on have reached, in GUI pixels, or 0: it only
     * grows during a talk, so what stands over the subtitles does not jump with every line, and is 0 again once it ends.
     */
    private static int talkRise;
    private static int cachedGuiHeight = -1;

    private static ClientDialogue.@Nullable Line cachedLine;
    private static int cachedMaxWidth = -1;
    private static @Nullable Language cachedLanguage;
    private static List<FormattedCharSequence> cachedWrapped = List.of();
    private static boolean cachedNamed;
    private static int cachedTextWidth;

    private DialogueHud() {}

    public static void reset() {
        talkRise = 0;
        cachedGuiHeight = -1;
        cachedLine = null;
        cachedMaxWidth = -1;
        cachedLanguage = null;
        cachedWrapped = List.of();
        cachedNamed = false;
        cachedTextWidth = 0;
    }

    public static void render(GuiGraphics graphics, DeltaTracker deltaTracker) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!ClientDialogue.isActive() || cachedGuiHeight != graphics.guiHeight()) {
            talkRise = 0;
            cachedGuiHeight = graphics.guiHeight();
        }
        if (minecraft.options.hideGui || minecraft.screen instanceof DialogueScreen) {
            return;
        }
        int top = renderLine(graphics, minecraft);
        if (ClientDialogue.waitsForAnswer()) {
            int promptTop = renderPrompt(graphics, minecraft, top >= 0 ? top : graphics.guiHeight() - BOTTOM_OFFSET);
            top = promptTop >= 0 ? promptTop : top;
        }
        if (top >= 0) {
            talkRise = Math.max(talkRise, graphics.guiHeight() - top);
        }
    }

    /** How far above the screen's bottom the subtitles of the talk going on reach, or 0 when there are none. */
    public static int talkRise() {
        return ClientDialogue.isActive() ? talkRise : 0;
    }

    /**
     * "[H] Answer" over the subtitles while a choice waits for the talk key, in the talk hint's look, with its timer
     * under it as a shrinking bar, as in the window. Drawn by the code; a texture can replace it later. Returns its
     * top, or -1 when no choice waits.
     */
    private static int renderPrompt(GuiGraphics graphics, Minecraft minecraft, int above) {
        ClientDialogue.Choices choices = ClientDialogue.choices();
        if (choices == null) {
            return -1;
        }
        MenuTheme theme = MenuThemes.INSTANCE.theme();
        Font font = minecraft.font;
        Component key = StoryboundClient.TALK.getTranslatedKeyMessage();
        Component label = ANSWER_PROMPT;
        int keyWidth = font.width(key) + 7;
        int width = keyWidth + 4 + font.width(label);
        int x = (graphics.guiWidth() - width) / 2;
        int y = above - 5 - PROMPT_HEIGHT - (choices.timeoutTicks() > 0 ? 4 : 0);
        HudChrome.goldKeycap(graphics, font, key, x, y, keyWidth, PROMPT_HEIGHT, theme.hudBackground(), 1f);
        graphics.drawString(font, label, x + keyWidth + 4, y + 2, theme.hudTitle(), true);
        if (choices.timeoutTicks() > 0) {
            int barY = y + PROMPT_HEIGHT + 3;
            HudChrome.goldBar(graphics, x, barY, width, 2, choices.timeLeft(), 1f);
        }
        return y;
    }

    /** The subtitle box of the line, if it has one; returns its top, or -1. */
    private static int renderLine(GuiGraphics graphics, Minecraft minecraft) {
        Font font = minecraft.font;
        long now = Util.getMillis();
        ClientDialogue.Chosen chosen = ClientDialogue.chosen();
        if (chosen != null) {
            DialogueChrome.renderChosen(graphics, font, chosen, now,
                    graphics.guiWidth() * 62 / 100, graphics.guiHeight() * 38 / 100);
        }
        ClientDialogue.Line line = ClientDialogue.line();
        if (line == null || !subtitled(line, minecraft)) {
            return -1;
        }
        MenuTheme theme = MenuThemes.INSTANCE.theme();
        boolean portrait = DialogueChrome.hasPortrait(minecraft, line);
        int portraitSpace = portrait ? DialogueChrome.PORTRAIT_SIZE + 8 : 0;
        int maxTextWidth = Math.max(80, Math.min(MAX_WIDTH, graphics.guiWidth() - 24 - portraitSpace - PADDING * 2));
        Language lang = Language.getInstance();
        if (cachedLine != line || cachedMaxWidth != maxTextWidth || cachedLanguage != lang) {
            cachedLine = line;
            cachedMaxWidth = maxTextWidth;
            cachedLanguage = lang;
            cachedWrapped = font.split(line.text(), maxTextWidth);
            cachedNamed = !line.name().getString().isEmpty();
            int width = 0;
            for (FormattedCharSequence wrapped : cachedWrapped) {
                width = Math.max(width, font.width(wrapped));
            }
            if (cachedNamed) {
                width = Math.max(width, font.width(line.name()));
            }
            cachedTextWidth = Math.max(60, width);
        }
        List<FormattedCharSequence> lines = cachedWrapped;
        boolean named = cachedNamed;
        int textWidth = cachedTextWidth;
        int contentHeight = (lines.size() + (named ? 1 : 0)) * LINE_HEIGHT - 1;
        int boxWidth = portraitSpace + textWidth + PADDING * 2;
        int boxHeight = Math.max(portrait ? DialogueChrome.PORTRAIT_SIZE + PADDING * 2 : 20, contentHeight + PADDING * 2);
        int boxX = (graphics.guiWidth() - boxWidth) / 2;
        int boxY = graphics.guiHeight() - BOTTOM_OFFSET - boxHeight;
        DialogueChrome.box(graphics, boxX, boxY, boxWidth, boxHeight, theme.hudBackground());
        if (portrait) {
            DialogueChrome.renderFrontPortrait(minecraft, graphics, line,
                    boxX + PADDING, boxY + (boxHeight - DialogueChrome.PORTRAIT_SIZE) / 2, DialogueChrome.PORTRAIT_SIZE);
        }
        int textX = boxX + PADDING + portraitSpace;
        int textY = boxY + (boxHeight - contentHeight) / 2;
        if (named) {
            graphics.drawString(font, line.name(), textX, textY, theme.hudTitle(), true);
            textY += LINE_HEIGHT;
        }
        if (line.isThinking()) {
            graphics.drawString(font, ThinkTime.dots(now), textX, textY, theme.hudText(), true);
        } else {
            DialogueText.draw(graphics, font, lines, textX, textY, LINE_HEIGHT, theme.hudText(), true, line.visibleChars());
        }
        return boxY;
    }

    /** Every line of a {@code hud} dialogue; in a {@code bubble} one, the lines without a bubble the player can see. */
    private static boolean subtitled(ClientDialogue.Line line, Minecraft minecraft) {
        return switch (ClientDialogue.presentation()) {
            case HUD -> true;
            // A narrator has no head to speak over, and the player's own head is out of sight in first person.
            case BUBBLE -> line.speaker().entityId() == -1 || minecraft.player != null && line.speaker().entityId() == minecraft.player.getId();
            case SCREEN -> false;
        };
    }
}
