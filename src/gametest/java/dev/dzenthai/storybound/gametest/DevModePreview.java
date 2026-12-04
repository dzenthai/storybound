package dev.dzenthai.storybound.gametest;

import com.google.gson.JsonElement;
import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.client.dev.ClientDevStore;
import dev.dzenthai.storybound.client.dev.DevModeScreen;
import dev.dzenthai.storybound.client.text.ClientConfigTexts;
import dev.dzenthai.storybound.core.data.ConfigStorySource;
import dev.dzenthai.storybound.core.data.DefinitionType;
import dev.dzenthai.storybound.core.data.DefinitionTypes;
import dev.dzenthai.storybound.core.data.ProjectSettings;
import dev.dzenthai.storybound.core.data.ValidationIssue;
import dev.dzenthai.storybound.core.text.ConfigTexts;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Screenshots of the dev mode editor over a real story folder, with no world or server: the story is read as the
 * server reads it for the editor's snapshot. Run with {@code gradlew runDevPreview}; the story is
 * {@code storybound.devPreviewStory}, the shots land in {@code run/dev-preview/screenshots}. Excluded from the release
 * jar.
 */
@EventBusSubscriber(modid = Storybound.MOD_ID, value = Dist.CLIENT)
public final class DevModePreview {
    private static boolean started;
    private static boolean ready;
    private static int ticks;

    private DevModePreview() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!Boolean.getBoolean("storybound.devPreview")) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getOverlay() != null) return;
        if (!started) {
            started = true;
            minecraft.options.languageCode = "ru_ru";
            minecraft.getLanguageManager().setSelected("ru_ru");
            minecraft.options.guiScale().set(0);
            minecraft.resizeDisplay();
            minecraft.reloadResourcePacks().thenRun(() -> minecraft.execute(() -> ready = true));
            return;
        }
        if (!ready) return;
        ticks++;
        if (ticks == 10) {
            loadStory(Path.of(System.getProperty("storybound.devPreviewStory")));
            minecraft.setScreen(new DevModeScreen(null));
        }
        // Every node of the chapter in sight at GUI scale 2 and 3; then a quest selected, its links lit.
        if (ticks == 20 || ticks == 50) {
            minecraft.options.guiScale().set(ticks == 20 ? 2 : 3);
            minecraft.resizeDisplay();
        }
        if (ticks == 30 || ticks == 60) frame(minecraft);
        if (ticks == 40) capture(minecraft, "dev-canvas-gui-2.png");
        if (ticks == 70) capture(minecraft, "dev-canvas-gui-3.png");
        if (ticks == 75) {
            minecraft.options.guiScale().set(2);
            minecraft.resizeDisplay();
        }
        if (ticks == 85) {
            frame(minecraft);
            select(minecraft, "vanilla:prologue/road_home");
        }
        if (ticks == 100) capture(minecraft, "dev-canvas-selected.png");
        // At 100%, as one works: on the selected quest, then nothing selected.
        if (ticks == 105) closeUp(minecraft, "vanilla:prologue/feast_and_raid");
        if (ticks == 120) capture(minecraft, "dev-canvas-100-selected.png");
        if (ticks == 125) select(minecraft, null);
        if (ticks == 140) capture(minecraft, "dev-canvas-100.png");
        // "Show all links" (a debugging view): every node, every link.
        if (ticks == 145) allLinks(minecraft);
        if (ticks == 150) frame(minecraft);
        if (ticks == 170) capture(minecraft, "dev-all-links.png");
        // A chapter of its own: its number and name over the map.
        if (ticks == 370) camera(minecraft, dev.dzenthai.storybound.client.dev.DevPreviewCamera::showFirstChapter);
        if (ticks == 375) frame(minecraft);
        if (ticks == 390) capture(minecraft, "dev-chapter.png");
        // A quest clicked: its window over the map.
        if (ticks == 395) camera(minecraft, screen -> dev.dzenthai.storybound.client.dev.DevPreviewCamera.openQuestWindow(screen, "vanilla:prologue/road_home"));
        if (ticks == 410) capture(minecraft, "dev-quest-window.png");
        if (ticks == 415) camera(minecraft, screen -> dev.dzenthai.storybound.client.dev.DevPreviewCamera.openQuestWindow(screen, "vanilla:prologue/village_voices"));
        if (ticks == 430) capture(minecraft, "dev-quest-window-2.png");
        if (ticks == 431) camera(minecraft, screen -> dev.dzenthai.storybound.client.dev.DevPreviewCamera.openQuestPart(screen, "vanilla:prologue/road_home", "stage:1", "stages", 1));
        if (ticks == 434) capture(minecraft, "dev-quest-stage.png");
        if (ticks == 435) camera(minecraft, screen -> dev.dzenthai.storybound.client.dev.DevPreviewCamera.openLibrary(screen, "CAST", "storybound:npc_binding", "vanilla:prologue/brann"));
        if (ticks == 450) capture(minecraft, "dev-library.png");
        if (ticks == 455) camera(minecraft, screen -> dev.dzenthai.storybound.client.dev.DevPreviewCamera.openLibrary(screen, "LOOSE", null, null));
        if (ticks == 470) capture(minecraft, "dev-library-loose.png");
        // A quest's port under the mouse: what a drag from it does.
        if (ticks == 472) camera(minecraft, screen -> dev.dzenthai.storybound.client.dev.DevPreviewCamera.hoverPort(screen, "vanilla:prologue/road_home"));
        if (ticks == 485) capture(minecraft, "dev-port.png");
        // An empty chapter: a faded quest with a "+" in the middle; then under the mouse.
        if (ticks == 490) camera(minecraft, screen -> dev.dzenthai.storybound.client.dev.DevPreviewCamera.emptyChapter(screen, false));
        if (ticks == 500) capture(minecraft, "dev-empty-chapter.png");
        if (ticks == 505) camera(minecraft, screen -> dev.dzenthai.storybound.client.dev.DevPreviewCamera.emptyChapter(screen, true));
        if (ticks == 515) capture(minecraft, "dev-empty-chapter-hover.png");
        // The library's other shelves: where each dialogue and marker is used.
        if (ticks == 516) camera(minecraft, screen -> dev.dzenthai.storybound.client.dev.DevPreviewCamera.openLibrary(screen, "DIALOGUES", null, null));
        if (ticks == 521) capture(minecraft, "dev-library-dialogues.png");
        if (ticks == 522) camera(minecraft, screen -> dev.dzenthai.storybound.client.dev.DevPreviewCamera.openLibrary(screen, "MARKERS", null, null));
        if (ticks == 527) capture(minecraft, "dev-library-markers.png");
        // The whole library scrolled a few notches: the lines cut at the edges, the bar part way down.
        if (ticks == 528) camera(minecraft, screen -> dev.dzenthai.storybound.client.dev.DevPreviewCamera.openLibrary(screen, "ALL", null, null));
        if (ticks == 531) camera(minecraft, screen -> dev.dzenthai.storybound.client.dev.DevPreviewCamera.scrollLibrary(screen, 3.5));
        if (ticks == 540) capture(minecraft, "dev-library-scrolled.png");
        if (ticks == 545) minecraft.stop();
    }

    /** The story's definitions, texts and settings into the editor, as the server's snapshot would bring them. */
    private static void loadStory(Path root) {
        List<ValidationIssue> issues = new ArrayList<>();
        Map<ResourceLocation, Map<ResourceLocation, String>> definitions = new LinkedHashMap<>();
        for (DefinitionType<?> type : DefinitionTypes.all()) {
            Map<ResourceLocation, JsonElement> files = new LinkedHashMap<>();
            ConfigStorySource.scan(root, type, files, issues);
            Map<ResourceLocation, String> encoded = new LinkedHashMap<>();
            files.forEach((id, json) -> encoded.put(id, json.toString()));
            definitions.put(type.id(), encoded);
        }
        ConfigTexts.Texts texts = ConfigTexts.load(root, issues);
        ClientConfigTexts.set(texts);
        ProjectSettings settings = ProjectSettings.load(root);
        String id = root.getFileName().toString();
        ClientDevStore.setProject(id, "[{\"id\":\"" + id + "\",\"title\":\"" + id + "\",\"enabled\":true}]", texts);
        ClientDevStore.setNamespace(settings.namespace());
        ClientDevStore.setSnapshot(definitions, issues.stream().map(ValidationIssue::describe).toList(),
                settings.sourceLanguage(), settings.languages());
        Storybound.LOGGER.info("Dev preview: {} definitions from {}, {} issues",
                definitions.values().stream().mapToInt(Map::size).sum(), root, issues.size());
    }


    private interface CameraStep {
        void run(DevModeScreen screen) throws ReflectiveOperationException;
    }

    private static void camera(Minecraft minecraft, CameraStep step) {
        if (!(minecraft.screen instanceof DevModeScreen screen)) {
            throw new IllegalStateException("The dev mode is not open");
        }
        try {
            step.run(screen);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot reach the story canvas", e);
        }
    }
    private static void frame(Minecraft minecraft) {
        if (!(minecraft.screen instanceof DevModeScreen screen)) {
            throw new IllegalStateException("The dev mode is not open");
        }
        try {
            dev.dzenthai.storybound.client.dev.DevPreviewCamera.frameStory(screen);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot reach the story canvas", e);
        }
    }

    private static void allLinks(Minecraft minecraft) {
        if (!(minecraft.screen instanceof DevModeScreen screen)) {
            throw new IllegalStateException("The dev mode is not open");
        }
        try {
            dev.dzenthai.storybound.client.dev.DevPreviewCamera.showAllLinks(screen);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot reach the story canvas", e);
        }
    }

    private static void closeUp(Minecraft minecraft, String id) {
        if (!(minecraft.screen instanceof DevModeScreen screen)) {
            throw new IllegalStateException("The dev mode is not open");
        }
        try {
            dev.dzenthai.storybound.client.dev.DevPreviewCamera.closeUp(screen, id);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot reach the story canvas", e);
        }
    }

    private static void select(Minecraft minecraft, @org.jetbrains.annotations.Nullable String id) {
        if (!(minecraft.screen instanceof DevModeScreen screen)) {
            throw new IllegalStateException("The dev mode is not open");
        }
        try {
            dev.dzenthai.storybound.client.dev.DevPreviewCamera.select(screen, id);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot reach the story canvas", e);
        }
    }

    private static void capture(Minecraft minecraft, String name) {
        Screenshot.grab(minecraft.gameDirectory, name, minecraft.getMainRenderTarget(),
                message -> Storybound.LOGGER.info("Dev preview: {}", message.getString()));
    }
}
