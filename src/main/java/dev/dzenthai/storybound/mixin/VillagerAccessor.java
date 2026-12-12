package dev.dzenthai.storybound.mixin;

import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * A villager's own way to open its trades, so reputation discounts and Hero of the Village apply (the {@code open_trade}
 * action). An invoker, not reflection: in the release jar Forge runs the game with obfuscated method names.
 */
@Mixin(Villager.class)
public interface VillagerAccessor {
    @Invoker("startTrading")
    void storybound$startTrading(Player player);
}
