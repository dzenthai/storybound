package dev.dzenthai.storybound.client;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * Shared HUD interaction chrome drawn strictly from {@code aseprite/palette/gold-palette.aseprite}
 * ({@link UiPalette#GOLD_GLINT}, {@link UiPalette#GOLD_LIGHT}, {@link UiPalette#GOLD}, {@link UiPalette#OCHRE},
 * {@link UiPalette#OCHRE_DARK}) on neutral dark HUD backgrounds.
 */
public final class HudChrome {
    private HudChrome() {}

    /**
     * A tactile beveled gold keycap (e.g. {@code [H]}, {@code [P]}): translucent dark interior, 5-tone gold rim with a
     * top-left glint and a 1px dark-ochre base lip directly below {@code y + height}, and a glint-gold key glyph with
     * dark-ochre drop shadow.
     */
    public static void goldKeycap(GuiGraphics graphics, Font font, Component key, int x, int y, int width, int height,
                                  int background, float alpha) {
        int bg = faded(background, alpha);
        int glint = rgb(UiPalette.GOLD_GLINT, alpha);
        int light = rgb(UiPalette.GOLD_LIGHT, alpha);
        int gold = rgb(UiPalette.GOLD, alpha);
        int ochre = rgb(UiPalette.OCHRE, alpha);
        int dark = rgb(UiPalette.OCHRE_DARK, alpha);
        int textX = x + (width - font.width(key) + 1) / 2;
        int textY = y + (height - font.lineHeight) / 2 + 1;
        graphics.drawManaged(() -> {
            graphics.fill(x + 1, y + 1, x + width - 1, y + height - 1, bg);
            // Top and left highlights.
            graphics.fill(x + 1, y, x + width - 1, y + 1, light);
            graphics.fill(x, y, x + 1, y + 1, glint);
            graphics.fill(x, y + 1, x + 1, y + height - 1, gold);
            // Right and bottom shadow rim.
            graphics.fill(x + width - 1, y, x + width, y + height - 1, ochre);
            graphics.fill(x, y + height - 1, x + width - 1, y + height, ochre);
            graphics.fill(x + width - 1, y + height - 1, x + width, y + height, dark);
            // 1px physical keycap lip under the bottom edge.
            graphics.fill(x + 1, y + height, x + width - 1, y + height + 1, dark);
            graphics.drawString(font, key, textX + 1, textY + 1, dark, false);
            graphics.drawString(font, key, textX, textY, light, false);
        });
    }

    /** A 1px beveled gold outline around a HUD prompt card using {@code gold-palette.aseprite}. */
    public static void goldFrame(GuiGraphics graphics, int x, int y, int width, int height, float alpha) {
        int light = rgb(UiPalette.GOLD_LIGHT, alpha);
        int gold = rgb(UiPalette.GOLD, alpha);
        int ochre = rgb(UiPalette.OCHRE, alpha);
        int dark = rgb(UiPalette.OCHRE_DARK, alpha);
        graphics.drawManaged(() -> {
            graphics.fill(x + 1, y, x + width - 1, y + 1, gold);
            graphics.fill(x, y, x + 1, y + 1, light);
            graphics.fill(x, y + 1, x + 1, y + height - 1, gold);
            graphics.fill(x + width - 1, y, x + width, y + height - 1, ochre);
            graphics.fill(x, y + height - 1, x + width - 1, y + height, ochre);
            graphics.fill(x + width - 1, y + height - 1, x + width, y + height, dark);
        });
    }

    /** A shrinking countdown bar on a neutral dark track, filled in gold with a light-gold leading edge. */
    public static void goldBar(GuiGraphics graphics, int x, int y, int width, int height, float progress, float alpha) {
        if (width <= 0 || height <= 0) {
            return;
        }
        int filled = Math.max(0, Math.min(width, Math.round(width * progress)));
        int track = faded(0xB0000000, alpha);
        int gold = rgb(UiPalette.GOLD, alpha);
        int light = rgb(UiPalette.GOLD_LIGHT, alpha);
        int ochre = rgb(UiPalette.OCHRE, alpha);
        graphics.drawManaged(() -> {
            graphics.fill(x, y, x + width, y + height, track);
            if (filled > 0) {
                graphics.fill(x, y, x + filled, y + height, gold);
                if (height >= 2) {
                    graphics.fill(x, y + height - 1, x + filled, y + height, ochre);
                }
                graphics.fill(x + filled - 1, y, x + filled, y + height, light);
            }
        });
    }

    public static int faded(int argb, float alpha) {
        int a = Math.max(4, Math.min(255, Math.round(((argb >>> 24) & 0xFF) * alpha)));
        return (a << 24) | (argb & 0xFFFFFF);
    }

    public static int rgb(int rgb, float alpha) {
        int a = Math.max(4, Math.min(255, Math.round(255 * alpha)));
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    /**
     * Renders a living entity inside {@code [x1, y1]..[x2, y2]} with inventory lighting, flushing any pending HUD
     * batch beforehand and flushing the entity buffer while {@link Lighting#setupForEntityInInventory()} is active
     * (HUD batching mods such as ImmediatelyFast otherwise defer {@link GuiGraphics#flush()} until after
     * {@link Lighting#setupFor3DItems()} has overwritten the lighting, darkening the portrait).
     */
    public static void renderEntityPortrait(Minecraft minecraft, GuiGraphics graphics, int x1, int y1, int x2, int y2,
                                            int scale, float yOffset, float angleX, float angleY, LivingEntity entity) {
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        graphics.bufferSource().endBatch();
        graphics.enableScissor(x1, y1, x2, y2);
        float centerX = (x1 + x2) / 2.0f;
        float centerY = (y1 + y2) / 2.0f;
        Quaternionf pose = new Quaternionf().rotateZ((float) Math.PI);
        Quaternionf camera = new Quaternionf().rotateX(angleY * 20.0f * (float) (Math.PI / 180.0));
        pose.mul(camera);
        float prevBodyRot = entity.yBodyRot;
        float prevYRot = entity.getYRot();
        float prevXRot = entity.getXRot();
        float prevHeadRotO = entity.yHeadRotO;
        float prevHeadRot = entity.yHeadRot;
        entity.yBodyRot = 180.0f + angleX * 20.0f;
        entity.setYRot(180.0f + angleX * 40.0f);
        entity.setXRot(-angleY * 20.0f);
        entity.yHeadRot = entity.getYRot();
        entity.yHeadRotO = entity.getYRot();
        float entityScale = entity.getScale();
        float adjustedScale = scale / entityScale;
        EntityRenderDispatcher dispatcher = minecraft.getEntityRenderDispatcher();
        MultiBufferSource.BufferSource entityBuffers = minecraft.renderBuffers().bufferSource();
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(centerX, centerY, 50.0);
            // As the inventory does it: PoseStack.scale with one negative axis ruins the normals in this version (the
            // lighting goes flat, black under a shader pack).
            graphics.pose().mulPoseMatrix(new Matrix4f().scaling(adjustedScale, adjustedScale, -adjustedScale));
            graphics.pose().translate(0.0f, entity.getBbHeight() / 2.0f + yOffset * entityScale, 0.0f);
            graphics.pose().mulPose(pose);
            Lighting.setupForEntityInInventory();
            dispatcher.overrideCameraOrientation(camera.conjugate(new Quaternionf()));
            dispatcher.setRenderShadow(false);
            RenderSystem.runAsFancy(() -> dispatcher.render(entity, 0.0, 0.0, 0.0, 0.0f, 1.0f,
                    graphics.pose(), entityBuffers, LightTexture.FULL_BRIGHT));
            entityBuffers.endBatch();
        } finally {
            dispatcher.setRenderShadow(true);
            graphics.pose().popPose();
            Lighting.setupFor3DItems();
            entity.yBodyRot = prevBodyRot;
            entity.setYRot(prevYRot);
            entity.setXRot(prevXRot);
            entity.yHeadRotO = prevHeadRotO;
            entity.yHeadRot = prevHeadRot;
            graphics.disableScissor();
        }
    }
}
