package dev.dzenthai.storybound.mixin.client;

import dev.dzenthai.storybound.client.camera.DialogueCamera;
import dev.dzenthai.storybound.client.camera.SceneCamera;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Right after the camera is set up for a frame, a scene's camera or else the dialogue camera may move it. Injected here rather than into
 * {@code Camera.setup}: camera mods may cancel {@code setup} (Epic Fight does with its own camera), and nothing
 * else moves the camera between this point and drawing. The high priority puts our call after other mods'
 * injections at the same point. {@code require = 0}: if another mod rewrites this method, the camera is simply off.
 */
@Mixin(value = GameRenderer.class, priority = 1500)
public abstract class GameRendererMixin {
    /** The scene's pose for the frame, before the game asks for the FOV (which 1.20.1 does before the camera's set-up). */
    @Inject(method = "renderLevel", at = @At("HEAD"), require = 0)
    private void storybound$sceneFrame(float partialTick, long finishTimeNano, com.mojang.blaze3d.vertex.PoseStack poseStack, CallbackInfo info) {
        SceneCamera.prepare(partialTick);
    }

    @Inject(method = "renderLevel",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/Camera;setup(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/world/entity/Entity;ZZF)V",
                    shift = At.Shift.AFTER),
            require = 0)
    private void storybound$dialogueCamera(float partialTick, long finishTimeNano, com.mojang.blaze3d.vertex.PoseStack poseStack, CallbackInfo info) {
        net.minecraft.client.Camera camera = ((GameRenderer) (Object) this).getMainCamera();
        if (!SceneCamera.apply(camera)) {
            DialogueCamera.apply(camera);
        }
    }
}
