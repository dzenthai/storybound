package dev.dzenthai.storybound.mixin.client;

import dev.dzenthai.storybound.client.sound.ClientStoryMusic;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.MusicManager;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vanilla picks its music every tick here; while the story's music asks for quiet ({@link ClientStoryMusic#silences}),
 * vanilla's song stops and none starts, and its next one may come as soon as the quiet is over.
 */
@Mixin(MusicManager.class)
public abstract class MusicManagerMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow @Nullable private SoundInstance currentMusic;
    @Shadow private int nextSongDelay;

    @Shadow public abstract void stopPlaying();

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void storybound$storyMusic(CallbackInfo info) {
        if (!ClientStoryMusic.silences(minecraft.getSituationalMusic())) {
            return;
        }
        if (currentMusic != null) {
            stopPlaying();
        }
        nextSongDelay = 0;
        info.cancel();
    }
}
