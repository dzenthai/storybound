package dev.dzenthai.storybound.mixin.client;

import dev.dzenthai.storybound.client.dev.DevModeScreen;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * In the dev mode editor a text field is drawn in the editor's own colours (charcoal, gold while focused) instead of
 * Minecraft's black box with a grey rim; everywhere else it stays as it is.
 */
@Mixin(EditBox.class)
public abstract class EditBoxMixin {
    @Redirect(method = "renderWidget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;blitSprite(Lnet/minecraft/resources/ResourceLocation;IIII)V"))
    private void storybound$editorField(GuiGraphics graphics, ResourceLocation sprite, int x, int y, int width, int height) {
        EditBox box = (EditBox) (Object) this;
        if (!DevModeScreen.drawField(graphics, x, y, width, height, box.isActive(), box.isFocused() || box.isHovered())) {
            graphics.blitSprite(sprite, x, y, width, height);
        }
    }
}
