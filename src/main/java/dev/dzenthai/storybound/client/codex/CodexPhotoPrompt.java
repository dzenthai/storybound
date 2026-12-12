package dev.dzenthai.storybound.client.codex;

import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.client.HudChrome;
import dev.dzenthai.storybound.client.ScreenFadeOverlay;
import dev.dzenthai.storybound.client.StoryboundClient;
import dev.dzenthai.storybound.client.UiPalette;
import dev.dzenthai.storybound.client.dev.DevFrameCapture;
import dev.dzenthai.storybound.client.dialogue.ClientDialogue;
import dev.dzenthai.storybound.client.dialogue.DialogueHud;
import dev.dzenthai.storybound.client.menu.MenuTheme;
import dev.dzenthai.storybound.client.menu.MenuThemes;
import dev.dzenthai.storybound.client.scene.ClientScene;
import dev.dzenthai.storybound.module.dialogue.DialogueDefinition.Presentation;
import java.util.ArrayDeque;
import java.util.Deque;
import net.minecraft.Util;
import dev.dzenthai.storybound.platform.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraftforge.client.event.InputEvent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * Non-intrusive HUD prompt shown when a player discovers a new place in the Codex: lets them press the interaction key
 * ({@link StoryboundClient#TALK}, default H) to open the 16:9 viewfinder and snap their own Codex photo, or press
 * Backspace (or simply keep playing until the timer fades out) to skip it.
 */
public final class CodexPhotoPrompt {
    public static final ResourceLocation HUD_LAYER = Storybound.id("codex_photo_prompt");
    private static final long DURATION_MILLIS = 15_000;
    private static final long FADE_MILLIS = 220;

    private record Pending(ResourceLocation entryId, Component title) {}

    private static final Deque<Pending> QUEUE = new ArrayDeque<>();
    private static @Nullable Pending current;
    private static long elapsedMs;
    private static long lastTickMs;

    private CodexPhotoPrompt() {}

    /** Offers a photo capture opportunity for a newly unlocked place entry (ignored if already queued or photographed). */
    public static void offer(ResourceLocation entryId, Component title) {
        if (PlayerCodexPhotos.hasPhoto(entryId)) {
            return;
        }
        if (current != null && current.entryId().equals(entryId)) {
            return;
        }
        for (Pending item : QUEUE) {
            if (item.entryId().equals(entryId)) {
                return;
            }
        }
        QUEUE.addLast(new Pending(entryId, title));
        if (current == null && canShow(Minecraft.getInstance())) {
            advance(Util.getMillis());
        }
    }

    public static boolean isActive() {
        return current != null && canShow(Minecraft.getInstance());
    }

    /** Player pressed the interaction key: launch the camera viewfinder for the discovered place. */
    public static boolean accept() {
        Pending pending = current;
        if (pending == null || DevFrameCapture.isActive()) {
            return false;
        }
        current = null;
        DevFrameCapture.captureForPlayer(pending.title(), null, image -> {
            Minecraft mc = Minecraft.getInstance();
            if (PlayerCodexPhotos.save(pending.entryId(), image) && mc.player != null) {
                mc.player.displayClientMessage(Component.translatable("storybound.codex.photo.saved", pending.title()), true);
            }
        });
        return true;
    }

    /** Player pressed the skip key: dismiss the current prompt and move on. */
    public static void skip() {
        if (current == null) {
            return;
        }
        current = null;
        elapsedMs = 0;
        lastTickMs = 0;
        if (canShow(Minecraft.getInstance())) {
            advance(Util.getMillis());
        }
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            clear();
            return;
        }
        long now = Util.getMillis();
        if (!canShow(mc)) {
            lastTickMs = now;
            return;
        }
        if (current == null && !QUEUE.isEmpty()) {
            advance(now);
            return;
        }
        if (current != null) {
            if (lastTickMs > 0) {
                elapsedMs += Math.max(0, Math.min(250, now - lastTickMs));
            }
            lastTickMs = now;
            if (elapsedMs >= DURATION_MILLIS) {
                skip();
            }
        }
    }

    public static void onKey(InputEvent.Key event) {
        if (!isActive() || event.getAction() != GLFW.GLFW_PRESS) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.options.hideGui) {
            return;
        }
        if (event.getKey() == GLFW.GLFW_KEY_BACKSPACE) {
            skip();
        }
    }

    public static void render(GuiGraphics graphics, DeltaTracker deltaTracker) {
        Pending pending = current;
        Minecraft mc = Minecraft.getInstance();
        if (pending == null || !canShow(mc)) {
            return;
        }
        long now = Util.getMillis();
        long elapsed = elapsedMs + (lastTickMs > 0 ? Math.max(0, Math.min(250, now - lastTickMs)) : 0);
        long remaining = DURATION_MILLIS - elapsed;
        if (remaining <= 0) {
            return;
        }
        float alpha = Math.min(
                Mth.clamp(elapsed / (float) FADE_MILLIS, 0f, 1f),
                Mth.clamp(remaining / (float) FADE_MILLIS, 0f, 1f));
        if (alpha < 0.05f) {
            return;
        }
        MenuTheme theme = MenuThemes.INSTANCE.theme();
        Font font = mc.font;
        Component title = Component.translatable("storybound.codex.photo.prompt_title", pending.title());
        boolean talkBound = !StoryboundClient.TALK.isUnbound();
        Component takeKey = talkBound ? StoryboundClient.TALK.getTranslatedKeyMessage() : null;
        Component takeLabel = talkBound
                ? Component.translatable("storybound.codex.photo.prompt_take")
                : Component.translatable("storybound.tip.unbound", Component.translatable(StoryboundClient.TALK.getName()));
        Component skipKey = Component.translatable("storybound.codex.photo.skip_key");
        Component skipLabel = Component.translatable("storybound.codex.photo.prompt_skip");

        int takeKeyW = takeKey == null ? 0 : font.width(takeKey) + 7;
        int takeBlockW = (takeKey == null ? 0 : takeKeyW + 4) + font.width(takeLabel);
        int skipKeyW = font.width(skipKey) + 6;
        int controlsW = takeBlockW + 12 + skipKeyW + 4 + font.width(skipLabel);
        int boxW = Math.max(font.width(title), controlsW) + 18;
        int boxH = 36;
        int rise = DialogueHud.talkRise();
        int bottom = rise > 0 ? Math.max(76, rise + 6) : 76;
        int x = (graphics.guiWidth() - boxW) / 2;
        int y = Math.max(4, graphics.guiHeight() - bottom - boxH);

        int bg = HudChrome.faded(theme.hudBackground(), alpha);
        int titleCol = HudChrome.faded(theme.hudTitle(), alpha);
        int mutedCol = HudChrome.rgb(UiPalette.IRON, alpha);
        int mutedBorder = HudChrome.rgb(UiPalette.IRON_DARK, alpha);

        graphics.fill(x, y, x + boxW, y + boxH, bg);
        HudChrome.goldFrame(graphics, x, y, boxW, boxH, alpha);

        // Title centered on top row.
        graphics.drawString(font, title, x + (boxW - font.width(title)) / 2, y + 5, titleCol, true);

        // Action key hints centered on bottom row: gold keycap & label for the primary interaction, neutral iron for skip.
        int rowY = y + 18;
        int cx = x + (boxW - controlsW) / 2;
        if (takeKey != null) {
            HudChrome.goldKeycap(graphics, font, takeKey, cx, rowY - 1, takeKeyW, 11, 0xCC000000, alpha);
            cx += takeKeyW + 4;
            graphics.drawString(font, takeLabel, cx, rowY + 1, titleCol, true);
        } else {
            graphics.drawString(font, takeLabel, cx, rowY + 1, mutedCol, true);
        }
        cx += font.width(takeLabel) + 12;

        graphics.fill(cx, rowY - 1, cx + skipKeyW, rowY + 10, HudChrome.faded(0xAA000000, alpha));
        graphics.renderOutline(cx, rowY - 1, skipKeyW, 11, mutedBorder);
        graphics.drawString(font, skipKey, cx + 3, rowY + 1, mutedCol, false);
        cx += skipKeyW + 4;
        graphics.drawString(font, skipLabel, cx, rowY + 1, mutedCol, true);

        // Thin gold countdown bar along the bottom edge.
        HudChrome.goldBar(graphics, x + 1, y + boxH - 2, boxW - 2, 1, remaining / (float) DURATION_MILLIS, alpha);
    }

    public static void clear() {
        QUEUE.clear();
        current = null;
        elapsedMs = 0;
        lastTickMs = 0;
    }

    private static boolean canShow(Minecraft mc) {
        return mc.player != null && mc.level != null && mc.player.isAlive()
                && !DevFrameCapture.isActive() && !mc.options.hideGui && mc.screen == null
                && !(ClientDialogue.isActive() && ClientDialogue.presentation() == Presentation.SCREEN)
                && !ClientScene.playing() && !ScreenFadeOverlay.isActive();
    }

    private static void advance(long now) {
        while (!QUEUE.isEmpty()) {
            Pending next = QUEUE.pollFirst();
            if (!PlayerCodexPhotos.hasPhoto(next.entryId())) {
                current = next;
                elapsedMs = 0;
                lastTickMs = now;
                return;
            }
        }
        current = null;
        elapsedMs = 0;
        lastTickMs = 0;
    }
}

