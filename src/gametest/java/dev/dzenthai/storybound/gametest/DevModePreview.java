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
        if (ticks == 160) minecraft.stop();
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
