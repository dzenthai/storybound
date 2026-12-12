package dev.dzenthai.storybound.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.client.camera.CameraIntegrations;
import dev.dzenthai.storybound.client.camera.DialogueCamera;
import dev.dzenthai.storybound.client.codex.BossesView;
import dev.dzenthai.storybound.client.codex.CodexView;
import dev.dzenthai.storybound.client.codex.EntityPortraits;
import dev.dzenthai.storybound.client.dev.MobFields;
import dev.dzenthai.storybound.client.dialogue.ClientDialogue;
import dev.dzenthai.storybound.client.dialogue.DialogueHud;
import dev.dzenthai.storybound.client.dialogue.SpeechBubbles;
import dev.dzenthai.storybound.client.dialogue.TalkHint;
import dev.dzenthai.storybound.client.document.DocumentScreen;
import dev.dzenthai.storybound.client.document.DocumentStyles;
import dev.dzenthai.storybound.client.journal.JournalView;
import dev.dzenthai.storybound.client.menu.AdventureMenu;
import dev.dzenthai.storybound.client.menu.MenuTab;
import dev.dzenthai.storybound.client.menu.MenuThemes;
import dev.dzenthai.storybound.client.quest.QuestHud;
import dev.dzenthai.storybound.client.quest.QuestsView;
import dev.dzenthai.storybound.client.text.ClientConfigTexts;
import dev.dzenthai.storybound.client.waypoint.AreaRings;
import dev.dzenthai.storybound.client.waypoint.ClientWaypoints;
import dev.dzenthai.storybound.client.waypoint.MapIntegrations;
import dev.dzenthai.storybound.client.waypoint.TraceTrails;
import dev.dzenthai.storybound.client.waypoint.WaypointMarkers;
import dev.dzenthai.storybound.client.waypoint.WaypointStyles;
import dev.dzenthai.storybound.core.data.DefinitionType;
import dev.dzenthai.storybound.core.data.DefinitionTypes;
import dev.dzenthai.storybound.module.document.DocumentDefinition;
import dev.dzenthai.storybound.module.document.DocumentRef;
import dev.dzenthai.storybound.module.document.DocumentRegistries;
import dev.dzenthai.storybound.module.quest.DifficultyScale;
import dev.dzenthai.storybound.network.TalkPayload;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import dev.dzenthai.storybound.platform.DeltaTracker;
import net.minecraftforge.common.MinecraftForge;
import dev.dzenthai.storybound.platform.PacketDistributor;
import org.lwjgl.glfw.GLFW;

public final class StoryboundClient {
    private static final String KEY_CATEGORY = "key.categories.storybound";
    public static final ResourceLocation OPEN_BOOK_MODEL = Storybound.id("item/document_book_open");

    /** Opens the Adventure Menu on the last used tab; also closes it. */
    public static final KeyMapping OPEN_MENU = new KeyMapping("key.storybound.adventure_menu",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_J, KEY_CATEGORY);
    public static final KeyMapping OPEN_QUESTS = new KeyMapping("key.storybound.quests",
            InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), KEY_CATEGORY);
    public static final KeyMapping OPEN_JOURNAL = new KeyMapping("key.storybound.journal",
            InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), KEY_CATEGORY);
    public static final KeyMapping OPEN_CODEX = new KeyMapping("key.storybound.codex",
            InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), KEY_CATEGORY);
    public static final KeyMapping OPEN_BOSSES = new KeyMapping("key.storybound.bosses",
            InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), KEY_CATEGORY);
    /** Talk to the NPC under the crosshair; its own key so right-click keeps trading and other mods' screens. */
    public static final KeyMapping TALK = new KeyMapping("key.storybound.talk",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_H, KEY_CATEGORY);

    private StoryboundClient() {}

    public static void init(IEventBus modBus) {
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, StoryboundClientConfig.SPEC);
        modBus.addListener(StoryboundClient::onClientSetup);
        modBus.addListener(StoryboundClient::onRegisterAdditionalModels);
        modBus.addListener(StoryboundClient::onRegisterKeys);
        modBus.addListener(StoryboundClient::onRegisterReloadListeners);
        modBus.addListener(StoryboundClient::onRegisterGuiLayers);
        modBus.addListener(StoryboundClient::onRegisterParticles);
        dev.dzenthai.storybound.client.sound.StoryAssets.register(modBus);
        MinecraftForge.EVENT_BUS.addListener(StoryboundClient::onClientTick);
        MinecraftForge.EVENT_BUS.addListener(StoryboundClient::onLoggingOut);
        MinecraftForge.EVENT_BUS.addListener(ScreenProjection::capture);
        WorldStoryButton.register();
        MinecraftForge.EVENT_BUS.addListener(AreaRings::onRenderLevel);
        MinecraftForge.EVENT_BUS.addListener(dev.dzenthai.storybound.client.waypoint.ScentStrands::onRenderLevel);
        MinecraftForge.EVENT_BUS.addListener(DialogueCamera::onRenderGuiLayer);
        MinecraftForge.EVENT_BUS.addListener(dev.dzenthai.storybound.client.camera.SceneCamera::onRenderGuiLayer);
        MinecraftForge.EVENT_BUS.addListener(dev.dzenthai.storybound.client.camera.SceneCamera::onRenderHand);
        MinecraftForge.EVENT_BUS.addListener(dev.dzenthai.storybound.client.camera.SceneCamera::onComputeFov);
        MinecraftForge.EVENT_BUS.addListener(dev.dzenthai.storybound.client.camera.SceneCamera::onComputeCameraAngles);
        MinecraftForge.EVENT_BUS.addListener(dev.dzenthai.storybound.client.camera.SceneCamera::onRenderHighlight);
        MinecraftForge.EVENT_BUS.addListener(dev.dzenthai.storybound.client.dev.ScenePreview::onRenderLevel);
        MinecraftForge.EVENT_BUS.addListener(DialogueCamera::onRenderHand);
        MinecraftForge.EVENT_BUS.addListener(DialogueCamera::onComputeFov);
        MinecraftForge.EVENT_BUS.addListener(DialogueCamera::onRenderHighlight);
        MinecraftForge.EVENT_BUS.addListener(StoryboundClientCommands::register);
        MinecraftForge.EVENT_BUS.addListener(dev.dzenthai.storybound.client.dev.DevWorldPicker::onInteractionTriggered);
        MinecraftForge.EVENT_BUS.addListener(dev.dzenthai.storybound.client.dev.DevTraceRecorder::onInteractionTriggered);
        MinecraftForge.EVENT_BUS.addListener(dev.dzenthai.storybound.client.dev.DevFrameCapture::onInteractionTriggered);
        MinecraftForge.EVENT_BUS.addListener(dev.dzenthai.storybound.client.dev.DevFrameCapture::onKey);
        MinecraftForge.EVENT_BUS.addListener(dev.dzenthai.storybound.client.dev.DevFrameCapture::onRenderGuiLayer);
        MinecraftForge.EVENT_BUS.addListener(dev.dzenthai.storybound.client.dev.DevFrameCapture::onRenderHand);
        MinecraftForge.EVENT_BUS.addListener(dev.dzenthai.storybound.client.dev.DevFrameCapture::onRenderHighlight);
        MinecraftForge.EVENT_BUS.addListener(dev.dzenthai.storybound.client.dev.DevFrameCapture::onRenderFramePre);
        MinecraftForge.EVENT_BUS.addListener(dev.dzenthai.storybound.client.dev.DevFrameCapture::onRenderFramePost);
        MinecraftForge.EVENT_BUS.addListener(dev.dzenthai.storybound.client.codex.CodexPhotoPrompt::onKey);
        MinecraftForge.EVENT_BUS.addListener(dev.dzenthai.storybound.client.tip.Tips::onKey);
        MinecraftForge.EVENT_BUS.addListener(dev.dzenthai.storybound.client.tip.Tips::onMouse);
        MinecraftForge.EVENT_BUS.addListener(dev.dzenthai.storybound.client.world.ClientWorldRules::onItemTooltip);
        dev.dzenthai.storybound.module.world.WorldRules.setClientCraftBlocker(dev.dzenthai.storybound.client.world.ClientWorldRules::isCraftBlocked);
    }

    private static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            // The item model picks the icon by document kind through this property.
            ItemProperties.register(DocumentRegistries.DOCUMENT_ITEM.get(), Storybound.id("kind"), (stack, level, entity, seed) -> {
                DocumentRef ref = DocumentRegistries.document(stack);
                DocumentDefinition definition = ref != null ? DocumentRegistries.DOCUMENTS.clientStore().getOrNull(ref.id()) : null;
                return definition != null ? definition.kind().modelPredicate() : 0f;
            });
            ItemProperties.register(DocumentRegistries.DOCUMENT_ITEM.get(), Storybound.id("open"), (stack, level, entity, seed) -> {
                Minecraft minecraft = Minecraft.getInstance();
                if (entity == null || entity != minecraft.player || !(minecraft.screen instanceof DocumentScreen)) {
                    return 0.0F;
                }
                return entity.getMainHandItem() == stack || entity.getOffhandItem() == stack ? 1.0F : 0.0F;
            });
            AdventureMenu.registerTab(new MenuTab(AdventureMenu.QUESTS, Component.translatable("storybound.quests.title"), 100,
                    () -> ClientModules.isEnabled("quests"), QuestsView::hasUnseen, QuestsView::new));
            AdventureMenu.registerTab(new MenuTab(AdventureMenu.JOURNAL, Component.translatable("storybound.journal.title"), 200,
                    () -> ClientModules.isEnabled("journal") && ClientJournal.isEnabled(), JournalView::hasUnseen, JournalView::new));
            AdventureMenu.registerTab(new MenuTab(AdventureMenu.CODEX, Component.translatable("storybound.codex.title"), 300,
                    () -> ClientModules.isEnabled("codex"), CodexView::hasUnseen, CodexView::new));
            AdventureMenu.registerTab(new MenuTab(AdventureMenu.BOSSES, Component.translatable("storybound.bosses.title"), 400,
                    () -> ClientModules.isEnabled("bosses"), BossesView::hasUnseen, BossesView::new));
            // Only where others can join: a server, or a world opened to LAN.
            AdventureMenu.registerTab(new MenuTab(AdventureMenu.PARTY, Component.translatable("storybound.party.title"), 500,
                    ClientParty::openToOthers, dev.dzenthai.storybound.client.party.PartyView::hasUnseen,
                    dev.dzenthai.storybound.client.party.PartyView::new));
            MapIntegrations.register();
            CameraIntegrations.register();
        });
    }

    private static void onRegisterAdditionalModels(ModelEvent.RegisterAdditional event) {
        event.register(OPEN_BOOK_MODEL);
    }

    private static void onRegisterKeys(RegisterKeyMappingsEvent event) {
        event.register(OPEN_MENU);
        event.register(OPEN_QUESTS);
        event.register(OPEN_JOURNAL);
        event.register(OPEN_CODEX);
        event.register(OPEN_BOSSES);
        event.register(TALK);
    }

    private static void onRegisterParticles(net.minecraftforge.client.event.RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(dev.dzenthai.storybound.module.waypoint.WaypointParticles.TRAIL.get(), dev.dzenthai.storybound.client.waypoint.TrailParticle.Provider::new);
        event.registerSpriteSet(dev.dzenthai.storybound.module.waypoint.WaypointParticles.WISP.get(), dev.dzenthai.storybound.client.waypoint.WispParticle.Provider::new);
    }

    private static void onRegisterReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(DocumentStyles.INSTANCE);
        event.registerReloadListener(MenuThemes.INSTANCE);
        event.registerReloadListener(WaypointStyles.INSTANCE);
        event.registerReloadListener(dev.dzenthai.storybound.client.codex.CodexImages.INSTANCE);
        event.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener) rm -> {
            dev.dzenthai.storybound.client.menu.JournalSkin.clearTextureCache();
            ReputationHud.clearTextureCache();
        });
    }

    // Below chat and titles, above the vanilla HUD; hidden by F1 and F3 like the rest of it.
    private static void onRegisterGuiLayers(RegisterGuiOverlaysEvent event) {
        ResourceLocation crosshair = VanillaGuiOverlay.CROSSHAIR.id();
        // Under the hotbar, the crosshair and the rest of the HUD: markers belong to the world. In 1.20.1 the hotbar
        // comes before the crosshair, so below the crosshair would be over the hotbar.
        event.registerBelow(VanillaGuiOverlay.HOTBAR.id(), "waypoint_markers", layer(WaypointMarkers::render));
        event.registerBelow(VanillaGuiOverlay.HOTBAR.id(), "speech_bubbles", layer(SpeechBubbles::render));
        event.registerAbove(crosshair, "talk_hint", layer(TalkHint::render));
        event.registerAbove(crosshair, "observation", layer(ObservationHud::render));
        event.registerAbove(VanillaGuiOverlay.BOSS_EVENT_PROGRESS.id(), "quest_tracker", layer(QuestHud::render));
        event.registerAbove(VanillaGuiOverlay.BOSS_EVENT_PROGRESS.id(), "reputation", layer(ReputationHud::render));
        event.registerBelow(VanillaGuiOverlay.CHAT_PANEL.id(), "dialogue_subtitles", layer(DialogueHud::render));
        event.registerAbove(Storybound.id("dialogue_subtitles"), dev.dzenthai.storybound.client.codex.CodexPhotoPrompt.HUD_LAYER.getPath(),
                layer(dev.dzenthai.storybound.client.codex.CodexPhotoPrompt::render));
        event.registerAbove(Storybound.id("dialogue_subtitles"), "tips", layer(dev.dzenthai.storybound.client.tip.Tips::render));
        // Over the world and the HUD, under the titles and the subtitles: text stands on the black.
        event.registerBelow(VanillaGuiOverlay.TITLE_TEXT.id(), "screen_fade", layer(ScreenFadeOverlay::render));
        event.registerAbove(crosshair, "dev_world_picker", layer(dev.dzenthai.storybound.client.dev.DevWorldPicker::renderHud));
        event.registerAbove(crosshair, "dev_trace_recorder", layer(dev.dzenthai.storybound.client.dev.DevTraceRecorder::renderHud));
        event.registerAbove(crosshair, dev.dzenthai.storybound.client.dev.DevFrameCapture.HUD_LAYER.getPath(),
                layer(dev.dzenthai.storybound.client.dev.DevFrameCapture::renderHud));
        event.registerAbove(crosshair, "story_debug", layer(DebugOverlay::render));
    }

    private interface HudLayer {
        void render(net.minecraft.client.gui.GuiGraphics graphics, DeltaTracker deltaTracker);
    }

    private static IGuiOverlay layer(HudLayer layer) {
        return (gui, graphics, partialTick, width, height) -> layer.render(graphics, DeltaTracker.of(partialTick));
    }

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        dev.dzenthai.storybound.client.dev.DevWorldPicker.tick();
        dev.dzenthai.storybound.client.dev.DevTraceRecorder.tick();
        dev.dzenthai.storybound.client.dev.DevFrameCapture.tick();
        dev.dzenthai.storybound.client.codex.CodexPhotoPrompt.tick();
        dev.dzenthai.storybound.client.tip.Tips.tick();
        dev.dzenthai.storybound.client.waypoint.TraceTrails.tick();
        openOnKey(OPEN_MENU, null);
        openOnKey(OPEN_QUESTS, AdventureMenu.QUESTS);
        openOnKey(OPEN_JOURNAL, AdventureMenu.JOURNAL);
        openOnKey(OPEN_CODEX, AdventureMenu.CODEX);
        openOnKey(OPEN_BOSSES, AdventureMenu.BOSSES);
        talkOnKey();
        TalkHint.tick();
        ClientWaypoints.tick();
        ClientDialogue.tick();
        DialogueCamera.tick();
        dev.dzenthai.storybound.client.scene.ClientScene.tick();
        ClientConfigTexts.install();
    }

    /** The entity a right-click would reach: under the crosshair and within interaction range. The server checks again. */
    private static void talkOnKey() {
        Minecraft minecraft = Minecraft.getInstance();
        while (TALK.consumeClick()) {
            if (minecraft.screen == null && ClientDialogue.waitsForAnswer()) {
                // A choice in subtitles waits: the key opens its answers, it does not talk to whoever is in sight.
                ClientDialogue.openChoices();
                continue;
            }
            if (minecraft.screen == null && !TalkHint.visible() && dev.dzenthai.storybound.client.codex.CodexPhotoPrompt.isActive()) {
                dev.dzenthai.storybound.client.codex.CodexPhotoPrompt.accept();
                continue;
            }
            if (minecraft.screen == null && minecraft.player != null && !minecraft.player.isSpectator()
                    && minecraft.hitResult instanceof EntityHitResult hit) {
                PacketDistributor.sendToServer(new TalkPayload(hit.getEntity().getId()));
            }
        }
    }

    private static void openOnKey(KeyMapping key, ResourceLocation tab) {
        Minecraft minecraft = Minecraft.getInstance();
        while (key.consumeClick()) {
            if (minecraft.screen == null && minecraft.player != null) {
                // The menu's own key opens the tab the tip in sight is about.
                AdventureMenu.open(tab != null ? tab : dev.dzenthai.storybound.client.tip.Tips.menuTab());
            }
        }
    }

    // Data from one server must not leak into the next session.
    private static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        dev.dzenthai.storybound.client.dev.ClientDevStore.clearProjects();
        dev.dzenthai.storybound.client.dev.DevModeScreen.clearProjects();
        for (DefinitionType<?> type : DefinitionTypes.all()) {
            type.clientStore().clear();
        }
        ClientStoryState.clear();
        dev.dzenthai.storybound.client.scene.ClientScene.reset();
        ClientJournal.clear();
        ClientQuests.clear();
        DebugOverlay.clear();
        ClientCodex.clear();
        ClientBosses.clear();
        ClientParty.clear();
        ReputationHud.clear();
        dev.dzenthai.storybound.client.dev.DevSoundPreview.stop();
        dev.dzenthai.storybound.client.dev.DevFrameCapture.clear();
        dev.dzenthai.storybound.client.codex.CodexImages.clear();
        dev.dzenthai.storybound.client.codex.CodexPhotoPrompt.clear();
        dev.dzenthai.storybound.client.codex.CodexView.clear();
        dev.dzenthai.storybound.client.tip.Tips.clear();
        dev.dzenthai.storybound.client.codex.PlayerCodexPhotos.clear();
        EntityPortraits.clear();
        MobFields.clear();
        dev.dzenthai.storybound.client.sound.ClientStoryMusic.clear();
        ScreenFadeOverlay.clear();
        ClientWaypoints.clear();
        WaypointMarkers.clear();
        AreaRings.clear();
        TraceTrails.clear();
        DifficultyScale.set(DifficultyScale.DEFAULT);
        ClientModules.clear();
        ClientDialogue.clear();
        TalkHint.clear();
        SpeechBubbles.clear();
        SeenMarks.reset();
        AdventureMenu.reset();
        ClientConfigTexts.clear();
        dev.dzenthai.storybound.client.world.ClientWorldRules.clear();
    }
}
