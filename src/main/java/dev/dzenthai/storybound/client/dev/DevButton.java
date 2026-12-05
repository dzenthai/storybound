package dev.dzenthai.storybound.client.dev;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;

/**
 * The dev mode's button, its glyph drawn as an icon ({@link DevIcons}): a dark plate a step lighter under the
 * pointer, the save button bronze ({@link DevUi#plate}); a button that shows a value, whether a click switches it or
 * opens its page ({@link #value}), is drawn as a field instead ({@link DevUi#input}), its words from the left; a plate
 * is only for an action. Every button the editor
 * adds becomes one ({@link DevModeScreen#add}): it presses the original and reads its words, its tooltip and whether
 * it is active every frame, so code that changes the original later still works.
 */
final class DevButton extends Button {
    private static final Set<Button> VALUES = Collections.newSetFromMap(new WeakHashMap<>());

    private final Button original;

    /** Marks a button as showing a field's value (a choice, yes or no, a picked thing), so it is drawn as a field. */
    static Button value(Button button) {
        VALUES.add(button);
        return button;
    }

    DevButton(Button original) {
        super(original.getX(), original.getY(), original.getWidth(), original.getHeight(), original.getMessage(),
                button -> original.onPress(), DEFAULT_NARRATION);
        this.original = original;
        this.active = original.active;
        this.visible = original.visible;
        setTooltip(original.getTooltip());
    }

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        Component originalMessage = original.getMessage();
        active = original.active;
        visible = original.visible;
        if (!visible) {
            return;
        }
        if (!getMessage().equals(originalMessage)) {
            setMessage(originalMessage);
        }
        if (getTooltip() != original.getTooltip()) {
            setTooltip(original.getTooltip());
        }
        boolean hover = active && isHoveredOrFocused();
        int x = getX();
        int y = getY();
        int w = getWidth();
        int h = getHeight();
        Font font = Minecraft.getInstance().font;
        Component message = getMessage();
        String label = message.getString();
        DevIcons.Split split = DevIcons.split(label);
        boolean value = VALUES.contains(original);
        if (value) {
            DevUi.input(graphics, x, y, w, h, active, hover);
        } else {
            // Saving is a form's main action: the one button that stays bronze.
            DevUi.plate(graphics, x, y, w, h, active, hover, "save".equals(split.icon()));
        }

        TextColor own = message.getStyle().getColor();
        int textColor = !active ? DevUi.MUTED : own != null ? 0xFF000000 | own.getValue() : hover ? DevUi.WARN : DevUi.TEXT;
        int iconColor = !active ? DevUi.MUTED : own != null ? textColor : hover ? DevUi.ACCENT : DevUi.LABEL;
        int room = w - 6;
        String text = split.text();
        int iconW = split.icon() == null ? 0 : DevIcons.SIZE + (text.isEmpty() ? 0 : DevIcons.GAP);
        // Words too long are cut with "…"; an icon alone is never cut, and no "…" is added when there are no words
        // (a narrow ✕ would get one after its icon and run out of the button).
        if (!text.isEmpty() && font.width(text) > room - iconW) {
            int fit = room - iconW - font.width("…");
            text = fit > 0 ? font.plainSubstrByWidth(text, fit) + "…" : "";
            if (text.isEmpty() && split.icon() != null) {
                iconW = DevIcons.SIZE;
            }
        }
        int contentW = iconW + font.width(text);
        // A value reads from the left, as typed words do in a field; an action stands in the middle of its plate.
        int left = value ? x + 5 : x + (w - contentW) / 2;
        // The icon in the middle of the height; the letters (7 high above their line) centred on it.
        int iconY = y + (h - DevIcons.SIZE) / 2;
        int textY = split.icon() != null ? iconY + (DevIcons.SIZE - 7) / 2 : y + (h - 7) / 2;
        if (split.icon() != null) {
            DevIcons.draw(graphics, split.icon(), left, iconY, iconColor);
        }
        graphics.drawString(font, text, left + iconW, textY, textColor, false);
    }

    /**
     * A width for a button of the label that keeps an icon exactly in the middle: odd, at least 19, the label
     * with room around it.
     */
    static int oddWidth(Font font, Component label) {
        int w = Math.max(19, DevIcons.width(font, label.getString()) + 10);
        return w % 2 == 0 ? w + 1 : w;
    }
}
