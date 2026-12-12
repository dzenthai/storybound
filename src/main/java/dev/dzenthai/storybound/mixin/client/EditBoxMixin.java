package dev.dzenthai.storybound.mixin.client;

import dev.dzenthai.storybound.client.dev.DevModeScreen;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * In the dev mode editor a text field is drawn in the editor's own colours (charcoal, gold while focused) instead of
 * Minecraft's black box with a grey rim; everywhere else it stays as it is. The editor's field takes the place of the
 * rim and box vanilla draws when the field is bordered.
 */
@Mixin(EditBox.class)
public abstract class EditBoxMixin {
    @Unique
    private static GuiGraphics storybound$graphics;

    @Shadow
    private boolean bordered;

    @Inject(method = "renderWidget", at = @At("HEAD"))
    private void storybound$keepGraphics(GuiGraphics graphics, int mouseX, int mouseY, float partialTick, CallbackInfo info) {
        storybound$graphics = graphics;
    }

    @Redirect(method = "renderWidget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/EditBox;isBordered()Z"))
    private boolean storybound$editorField(EditBox box) {
        if (!bordered) {
            return false;
        }
        return !DevModeScreen.drawField(storybound$graphics, box.getX(), box.getY(), box.getWidth(), box.getHeight(), box.isActive(),
                box.isFocused() || box.isHovered());
    }
}
