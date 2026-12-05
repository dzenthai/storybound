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
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

@Mod(Storybound.MOD_ID)
public final class Storybound {
    public static final String MOD_ID = "storybound";
    public static final Logger LOGGER = LogUtils.getLogger();

    public Storybound(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.COMMON, StoryboundConfig.COMMON_SPEC);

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

        modBus.addListener(StoryboundNetwork::register);
        StoryboundDataEvents.register(NeoForge.EVENT_BUS);
        HeadlessValidation.register(NeoForge.EVENT_BUS);
        StoryDebug.register(NeoForge.EVENT_BUS);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) ->
                dev.dzenthai.storybound.core.dev.DevModeServer.forget(event.getEntity().getUUID()));
        StateEvents.register(NeoForge.EVENT_BUS);
        dev.dzenthai.storybound.core.state.PartySync.register(NeoForge.EVENT_BUS);
        LogicEvents.register(NeoForge.EVENT_BUS);
        DocumentEvents.register(NeoForge.EVENT_BUS);
        dev.dzenthai.storybound.module.journal.JournalBooks.register(NeoForge.EVENT_BUS);
        QuestEvents.register(NeoForge.EVENT_BUS);
        DialogueEvents.register(NeoForge.EVENT_BUS);
        CodexEvents.register(NeoForge.EVENT_BUS);
        BossEvents.register(NeoForge.EVENT_BUS);
        WaypointEvents.register(NeoForge.EVENT_BUS);
        dev.dzenthai.storybound.module.scene.Scenes.register(NeoForge.EVENT_BUS);
        dev.dzenthai.storybound.module.music.MusicRegistries.register(NeoForge.EVENT_BUS);
        dev.dzenthai.storybound.module.world.WorldRuleEvents.register(NeoForge.EVENT_BUS);
        NeoForge.EVENT_BUS.addListener(StoryboundCommands::register);
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }
}
