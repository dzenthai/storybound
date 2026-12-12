package dev.dzenthai.storybound.mixin;

import dev.dzenthai.storybound.module.dialogue.NpcMovement;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** An NPC held in place or walked by its binding is moved after the mob's own tick, so its AI cannot undo it. */
@Mixin(Mob.class)
public abstract class MobTickMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void storybound$afterTick(CallbackInfo info) {
        NpcMovement.afterTick((Mob) (Object) this);
    }
}
