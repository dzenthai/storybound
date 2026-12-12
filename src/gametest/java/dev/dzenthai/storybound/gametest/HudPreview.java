package dev.dzenthai.storybound.gametest;

import dev.dzenthai.storybound.Storybound;
import java.io.File;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.TickEvent;

/**
 * Screenshots of the HUD over a real world, all at once: a fresh flat world with cheats, the {@code campfire} debug
 * scenario (an NPC beside the player, a quest started: its title on the screen and its toast), the quest pinned in the
 * tracker, a waypoint ahead, the player looking at the NPC (the talk hint), then a line of its subtitles. Run with
 * {@code gradlew runHudPreview}; shots in {@code run/hud-preview/screenshots}. Excluded from the release jar.
 */
@Mod.EventBusSubscriber(modid = Storybound.MOD_ID, value = Dist.CLIENT)
public final class HudPreview {
    private static final String WORLD = "hud-preview";
    private static boolean created;
    private static int ticks;

    private HudPreview() {}

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (!Boolean.getBoolean("storybound.hudPreview")) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getOverlay() != null) return;
        if (!created) {
            if (minecraft.screen instanceof TitleScreen) {
                created = true;
                // The window runs in the background: no pause when it is not focused.
                minecraft.options.pauseOnLostFocus = false;
                createWorld(minecraft);
            }
            return;
        }
        if (minecraft.player == null || minecraft.level == null) return;
        if (minecraft.screen instanceof net.minecraft.client.gui.screens.PauseScreen) {
            minecraft.setScreen(null);
        }
        if (minecraft.screen != null) return;
        ticks++;
        if (ticks == 40) {
            // GUI scale 3 as at 1080p; no vanilla tutorial toast; chat on for the commands (the options keep it hidden
            // from a run before).
            minecraft.options.chatVisibility().set(net.minecraft.world.entity.player.ChatVisiblity.FULL);
            minecraft.options.guiScale().set(3);
            minecraft.resizeDisplay();
            minecraft.options.tutorialStep = net.minecraft.client.tutorial.TutorialSteps.NONE;
            minecraft.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
            minecraft.getToasts().clear();
            command(minecraft, "gamerule doDaylightCycle false");
            command(minecraft, "gamerule doWeatherCycle false");
            command(minecraft, "time set 6000");
            command(minecraft, "weather clear");
            look(minecraft);
        }
        if (ticks == 60) command(minecraft, "storybound debug scenario campfire");
        if (ticks == 65) {
            // A step and a half back from the NPC: still within reach for the talk hint, more of the world in sight.
            command(minecraft, "tp @s ~-1.5 ~ ~");
            command(minecraft, "storybound quest track @s scenario:campfire/quest");
            command(minecraft, "storybound waypoint add preview:camp ~24 ~ ~-6 Old Camp");
        }
        if (ticks == 70) {
            look(minecraft);
            // No chat over the subtitles; hidden only now, as hidden chat sends no commands either.
            minecraft.options.chatVisibility().set(net.minecraft.world.entity.player.ChatVisiblity.HIDDEN);
        }
        if (ticks == 175) minecraft.options.chatVisibility().set(net.minecraft.world.entity.player.ChatVisiblity.FULL);
        if (ticks == 185) minecraft.options.chatVisibility().set(net.minecraft.world.entity.player.ChatVisiblity.HIDDEN);
        if (ticks == 95) capture(minecraft, "hud-quest-start.png");
        if (ticks == 170) capture(minecraft, "hud-tracker-marker.png");
        if (ticks == 180) command(minecraft, "storybound dialogue start @s scenario:campfire/callout @e[tag=scenario_brann,limit=1]");
        if (ticks == 230) capture(minecraft, "hud-subtitles.png");
        if (ticks == 250) minecraft.stop();
    }

    /** A fresh flat creative world with cheats, in place of the one of the run before. */
    private static void createWorld(Minecraft minecraft) {
        File saves = new File(minecraft.gameDirectory, "saves/" + WORLD);
        try {
            org.apache.commons.io.FileUtils.deleteDirectory(saves);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Cannot clear the preview world", e);
        }
        LevelSettings settings = new LevelSettings(WORLD, GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                new GameRules(), WorldDataConfiguration.DEFAULT);
        minecraft.createWorldOpenFlows().createFreshLevel(WORLD, settings, new WorldOptions(1L, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value()
                        .createWorldDimensions());
    }

    /** Facing east, where the scenario puts the NPC three blocks away, a little down so the crosshair is on it. */
    private static void look(Minecraft minecraft) {
        minecraft.player.setYRot(-90f);
        minecraft.player.setXRot(4f);
        minecraft.player.setYHeadRot(-90f);
    }

    private static void command(Minecraft minecraft, String command) {
        minecraft.player.connection.sendCommand(command);
    }

    private static void capture(Minecraft minecraft, String name) {
        Screenshot.grab(minecraft.gameDirectory, name, minecraft.getMainRenderTarget(),
                message -> Storybound.LOGGER.info("HUD preview: {}", message.getString()));
    }
}
