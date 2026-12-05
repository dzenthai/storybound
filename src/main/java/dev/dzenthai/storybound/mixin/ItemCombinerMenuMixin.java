package dev.dzenthai.storybound.mixin;

import dev.dzenthai.storybound.module.world.WorldRules;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.inventory.SmithingMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * {@code ItemCombinerMenu}'s result slot overrides {@code Slot.mayPickup(Player)} to delegate to
 * {@code ItemCombinerMenu.mayPickup(Player, boolean)} without calling {@code super}, bypassing {@link SlotMixin}.
 * Intercepts {@link SmithingMenu} and {@link AnvilMenu} directly so craft-locked items cannot be taken from either.
 */
@Mixin({SmithingMenu.class, AnvilMenu.class})
public abstract class ItemCombinerMenuMixin {
    @Inject(method = "mayPickup", at = @At("HEAD"), cancellable = true)
    private void storybound$blockLockedCraft(Player player, boolean hasStack, CallbackInfoReturnable<Boolean> cir) {
        if (!hasStack) {
            return;
        }
        ItemCombinerMenu menu = (ItemCombinerMenu) (Object) this;
        if (WorldRules.isCraftBlocked(player, menu.getSlot(menu.getResultSlot()).getItem())) {
            cir.setReturnValue(false);
        }
    }
}
