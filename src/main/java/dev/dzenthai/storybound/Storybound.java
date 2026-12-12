package dev.dzenthai.storybound;

import com.mojang.logging.LogUtils;
import dev.dzenthai.storybound.command.StoryboundCommands;
import dev.dzenthai.storybound.compat.cutscene.Cutscenes;
import dev.dzenthai.storybound.config.StoryboundConfig;
import dev.dzenthai.storybound.core.CoreDefinitions;
import dev.dzenthai.storybound.core.data.HeadlessValidation;
import dev.dzenthai.storybound.core.data.StoryFolder;
import dev.dzenthai.storybound.core.data.StoryboundDataEvents;
import dev.dzenthai.storybound.core.data.ValidationService;
import dev.dzenthai.storybound.core.dev.StoryDebug;
import dev.dzenthai.storybound.core.logic.LogicEvents;
import dev.dzenthai.storybound.core.logic.LogicRegistries;
import dev.dzenthai.storybound.core.state.StateEvents;
import dev.dzenthai.storybound.core.state.StoryAttachments;
import dev.dzenthai.storybound.module.boss.BossEvents;
import dev.dzenthai.storybound.module.boss.BossRegistries;
import dev.dzenthai.storybound.module.codex.CodexEvents;
import dev.dzenthai.storybound.module.codex.CodexRegistries;
import dev.dzenthai.storybound.module.dialogue.DialogueEvents;
import dev.dzenthai.storybound.module.dialogue.DialogueRegistries;
import dev.dzenthai.storybound.module.document.DocumentEvents;
import dev.dzenthai.storybound.module.document.DocumentRegistries;
import dev.dzenthai.storybound.module.journal.Journal;
import dev.dzenthai.storybound.module.quest.QuestEvents;
import dev.dzenthai.storybound.module.quest.QuestRegistries;
import dev.dzenthai.storybound.module.waypoint.WaypointEvents;
import dev.dzenthai.storybound.module.waypoint.WaypointRegistries;
import dev.dzenthai.storybound.network.StoryboundNetwork;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.common.MinecraftForge;
import org.slf4j.Logger;
import dev.dzenthai.storybound.platform.Attachments;

@Mod(Storybound.MOD_ID)
public final class Storybound {
    public static final String MOD_ID = "storybound";
    public static final Logger LOGGER = LogUtils.getLogger();

    public Storybound() {
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, StoryboundConfig.COMMON_SPEC);
        Attachments.register(modBus);

        LogicRegistries.register(modBus);
        CoreDefinitions.bootstrap();
        StoryAttachments.register(modBus);
        dev.dzenthai.storybound.module.waypoint.WaypointParticles.register(modBus);
        DocumentRegistries.register(modBus);
        Journal.register(modBus);
        QuestRegistries.register(modBus);
        DialogueRegistries.register(modBus);
        CodexRegistries.register(modBus);
        BossRegistries.register(modBus);
        WaypointRegistries.register(modBus);
        dev.dzenthai.storybound.module.scene.SceneRegistries.register(modBus);
        dev.dzenthai.storybound.module.world.WorldRuleRegistries.register(modBus);
        Cutscenes.register(modBus);
        // After every definition type is known: the story folder gets a folder for each.
        StoryFolder.createIfMissing();
        dev.dzenthai.storybound.core.data.WorldStory.register();
        ValidationService.registerValidator(StoryFolder::validate);
        dev.dzenthai.storybound.core.logic.VanillaScripts.register();

        StoryboundNetwork.register();
        StoryboundDataEvents.register(MinecraftForge.EVENT_BUS);
        HeadlessValidation.register(MinecraftForge.EVENT_BUS);
        StoryDebug.register(MinecraftForge.EVENT_BUS);
        MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) ->
                dev.dzenthai.storybound.core.dev.DevModeServer.forget(event.getEntity().getUUID()));
        StateEvents.register(MinecraftForge.EVENT_BUS);
        dev.dzenthai.storybound.core.state.PartySync.register(MinecraftForge.EVENT_BUS);
        LogicEvents.register(MinecraftForge.EVENT_BUS);
        DocumentEvents.register(MinecraftForge.EVENT_BUS);
        dev.dzenthai.storybound.module.journal.JournalBooks.register(MinecraftForge.EVENT_BUS);
        QuestEvents.register(MinecraftForge.EVENT_BUS);
        DialogueEvents.register(MinecraftForge.EVENT_BUS);
        CodexEvents.register(MinecraftForge.EVENT_BUS);
        BossEvents.register(MinecraftForge.EVENT_BUS);
        WaypointEvents.register(MinecraftForge.EVENT_BUS);
        dev.dzenthai.storybound.module.scene.Scenes.register(MinecraftForge.EVENT_BUS);
        dev.dzenthai.storybound.module.music.MusicRegistries.register(MinecraftForge.EVENT_BUS);
        dev.dzenthai.storybound.module.world.WorldRuleEvents.register(MinecraftForge.EVENT_BUS);
        MinecraftForge.EVENT_BUS.addListener(StoryboundCommands::register);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            dev.dzenthai.storybound.client.StoryboundClient.init(modBus);
        }
    }

    public static ResourceLocation id(String path) {
        return new ResourceLocation(MOD_ID, path);
    }
}
