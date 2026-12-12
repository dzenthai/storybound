package dev.dzenthai.storybound.gametest;

import dev.dzenthai.storybound.Storybound;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.world.level.GameRules;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The game rules vanilla's GameTest server gives its world: no mobs spawning on their own, no weather changing. Forge's
 * GameTest server makes its world as a dedicated server does, with the default rules, so the tests would meet the
 * night's zombies and the rain. Set before the first test. GameTest server only; the mod never ships this.
 */
@Mod.EventBusSubscriber(modid = Storybound.MOD_ID)
public final class GameTestWorldRules {
    private GameTestWorldRules() {}

    @SubscribeEvent
    public static void onStarted(ServerStartedEvent event) {
        if (!(event.getServer() instanceof GameTestServer server)) {
            return;
        }
        GameRules rules = server.getGameRules();
        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, server);
    }
}
