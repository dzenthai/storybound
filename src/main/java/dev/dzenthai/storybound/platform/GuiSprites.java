package dev.dzenthai.storybound.platform;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** The mod's GUI sprites: each is its own texture under {@code textures/gui/sprites/}, drawn whole into the box. */
public final class GuiSprites {
    private GuiSprites() {}

    public static void blit(GuiGraphics graphics, ResourceLocation sprite, int x, int y, int width, int height) {
        ResourceLocation texture = new ResourceLocation(sprite.getNamespace(), "textures/gui/sprites/" + sprite.getPath() + ".png");
        graphics.blit(texture, x, y, width, height, 0f, 0f, 1, 1, 1, 1);
    }
}
