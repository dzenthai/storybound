package dev.dzenthai.storybound.core.dev;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonWriter;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.core.CoreDefinitions;
import dev.dzenthai.storybound.core.data.ConfigStorySource;
import dev.dzenthai.storybound.core.data.DefinitionType;
import dev.dzenthai.storybound.core.data.DefinitionTypes;
import dev.dzenthai.storybound.core.data.ProjectSettings;
import dev.dzenthai.storybound.core.data.StoryProjects;
import dev.dzenthai.storybound.core.data.ValidationIssue;
import dev.dzenthai.storybound.core.data.ValidationReport;
import dev.dzenthai.storybound.core.data.ValidationService;
import dev.dzenthai.storybound.core.logic.StoryEvents;
import dev.dzenthai.storybound.core.state.QuestStatus;
import dev.dzenthai.storybound.core.story.StoryRenames;
import dev.dzenthai.storybound.core.text.ConfigTexts;
import dev.dzenthai.storybound.module.boss.BossEvents;
import dev.dzenthai.storybound.module.codex.CodexEvents;
import dev.dzenthai.storybound.module.dialogue.DialogueRegistries;
import dev.dzenthai.storybound.module.dialogue.Dialogues;
import dev.dzenthai.storybound.module.dialogue.NpcBindings;
import dev.dzenthai.storybound.module.document.DocumentDefinition;
import dev.dzenthai.storybound.module.document.DocumentRegistries;
import dev.dzenthai.storybound.module.document.Documents;
import dev.dzenthai.storybound.module.quest.QuestEvents;
import dev.dzenthai.storybound.module.quest.Quests;
import dev.dzenthai.storybound.module.waypoint.Waypoints;
import dev.dzenthai.storybound.network.ConfigTextsPayload;
import dev.dzenthai.storybound.network.DefinitionSync;
import dev.dzenthai.storybound.network.DevModePayloads;
import dev.dzenthai.storybound.network.StoryboundNetwork;
import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import dev.dzenthai.storybound.platform.Codecs;

/**
 * The server side of the dev mode editor. Every request needs permission level 2. A save writes the story folder
 * ({@code config/storybound/}), replaces the definition in the server store, rebuilds what a data load rebuilds,
 * re-validates and syncs every online player; nothing outside the story folder is ever written.
 */
public final class DevModeServer {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private DevModeServer() {}

    public static Path root(ServerPlayer player) {
        String id = DevProjects.selected(player);
        // No story at all yet: the story folder itself, whose files the next start moves into one.
        return id.isEmpty() ? StoryProjects.primaryRoot() : StoryProjects.get(ConfigStorySource.root(), id).root();
    }

    /**
     * How many editor requests each operator has sent, taken or refused: every snapshot says it, so the editor knows
     * which of its own writes the snapshot already answers (see {@code ClientDevStore}). By the player's id, not the
     * player object (dying and respawning makes a new one, and the count must go on as the editor's does); forgotten
     * when the player leaves, as the editor starts counting again on its next connection.
     */
    private static final java.util.Map<java.util.UUID, Integer> RECEIVED = new java.util.HashMap<>();

    /** One more editor request from the operator, counted as it arrives, before it is handled. */
    public static void received(ServerPlayer player) {
        RECEIVED.merge(player.getUUID(), 1, Integer::sum);
    }

    /** The player left: their editor counts from nought on its next connection. */
    public static void forget(java.util.UUID player) {
        RECEIVED.remove(player);
    }

    public static void sendSnapshot(ServerPlayer player) {
        if (!player.hasPermissions(2)) {
            return;
        }
        DevProjects.sendState(player);
        Path projectRoot = root(player);
        boolean isPrimary = projectRoot.equals(StoryProjects.primaryRoot());
        RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, player.server.registryAccess());
        Map<ResourceLocation, Map<ResourceLocation, String>> definitions = new LinkedHashMap<>();
        for (DefinitionType<?> type : DefinitionTypes.all()) {
            definitions.put(type.id(), encodeProject(projectRoot, isPrimary, type, ops));
        }
        // The report as of the last data load or save (both validate); opening the editor does not re-run the checks.
        ValidationReport report = ValidationService.current();
        List<String> issues = report.issues().stream().map(ValidationIssue::describe).toList();
        ProjectSettings settings = ProjectSettings.load(projectRoot);
        StoryboundNetwork.sendToPlayer(player, new DevModePayloads.ProjectOptions(GSON.toJson(ProjectSettings.options(projectRoot))));
        StoryboundNetwork.sendToPlayer(player, new DevModePayloads.Snapshot(definitions, issues, settings.sourceLanguage(), settings.languages(), settings.namespace(),
                serverLists(player.server), RECEIVED.getOrDefault(player.getUUID(), 0)));
    }

    /**
     * The settings window's preferences ({@link ProjectSettings#OPTIONS}): checked, written into {@code project.json}
     * (what is left out is taken out of it) and loaded as a reload would.
     */
    public static void saveProjectOptions(ServerPlayer player, String json) {
        if (!player.hasPermissions(2)) {
            return;
        }
        String problem;
        JsonObject options = null;
        try {
            JsonElement parsed = JsonParser.parseString(json);
            options = parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
            problem = options == null ? "not an object" : optionsProblem(options);
        } catch (com.google.gson.JsonParseException e) {
            problem = e.getMessage();
        }
        if (problem != null) {
            player.sendSystemMessage(Component.literal("Story settings not saved: " + problem).withStyle(ChatFormatting.RED));
            sendSnapshot(player);
            return;
        }
        try {
            ProjectSettings.saveOptions(root(player), options);
        } catch (IOException | IllegalArgumentException e) {
            player.sendSystemMessage(Component.literal("Could not save project settings: " + e.getMessage()).withStyle(ChatFormatting.RED));
            sendSnapshot(player);
            return;
        }
        rebuildAndSync(player.server);
        sendSnapshot(player);
    }

    /** What keeps the settings from being written, or null: an unknown key, a yes/no that is not one, a scale that does not load. */
    public static @Nullable String optionsProblem(JsonObject options) {
        for (String key : options.keySet()) {
            if (!ProjectSettings.OPTIONS.contains(key)) {
                return "unknown setting " + key;
            }
        }
        for (String key : List.of("track_given_quests")) {
            JsonElement value = options.get(key);
            if (value != null && !(value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean())) {
                return key + " is not yes or no";
            }
        }
        JsonElement difficulty = options.get("difficulty");
        if (difficulty != null) {
            if (!difficulty.isJsonObject()) {
                return "difficulty is not an object";
            }
            try {
                dev.dzenthai.storybound.module.quest.DifficultyScale.parse(difficulty.getAsJsonObject());
            } catch (RuntimeException e) {
                return "the difficulty scale does not load (every level needs an id, a colour is #RRGGBB): " + e.getMessage();
            }
        }
        JsonElement spawn = options.get("spawn");
        if (spawn != null) {
            if (!spawn.isJsonObject()) {
                return "spawn is not an object";
            }
            JsonObject spawnObj = spawn.getAsJsonObject();
            if (!spawnObj.entrySet().isEmpty()) {
                try {
                    dev.dzenthai.storybound.module.world.StoryWorldSpawn.parse(spawnObj);
                } catch (IllegalArgumentException e) {
                    return e.getMessage();
                }
            }
        }
        return null;
    }

    /**
     * Ids only the server knows, for the editor's pickers: advancements (without the recipe book's, a thousand of them)
     * and loot tables.
     */
    static Map<String, List<String>> serverLists(net.minecraft.server.MinecraftServer server) {
        List<String> advancements = server.getAdvancements().getAllAdvancements().stream().map(net.minecraft.advancements.Advancement::getId)
                .filter(id -> !id.getPath().startsWith("recipes/")).map(ResourceLocation::toString).sorted().toList();
        List<String> lootTables = server.getLootData().getKeys(net.minecraft.world.level.storage.loot.LootDataType.TABLE).stream()
                .map(ResourceLocation::toString).sorted().toList();
        Map<String, List<String>> lists = new LinkedHashMap<>();
        lists.put("advancement", advancements);
        lists.put("loot_table", lootTables);
        // Dimension → biomes, structure → biomes, so the editor lists only what can be.
        lists.putAll(dev.dzenthai.storybound.core.logic.WorldPlaces.forEditor(server));
        return lists;
    }

    /**
     * Every definition as the editor edits it: the story folder's file as the author wrote it (field order, defaults
     * written out, fields the game does not know), else, for a datapack's definition, as the codec writes it.
     */
    private static <T> Map<ResourceLocation, String> encodeProject(Path root, boolean isPrimary, DefinitionType<T> type, RegistryOps<JsonElement> ops) {
        Map<ResourceLocation, String> result = new LinkedHashMap<>();
        Map<ResourceLocation, JsonElement> files = new LinkedHashMap<>();
        ConfigStorySource.scan(root, type, files, new java.util.ArrayList<>());
        // The primary story also shows what no story holds (a datapack's): saved, it goes into that story.
        if (isPrimary) {
            encodeStore(type, ops, root, files, result);
        }
        files.forEach((id, json) -> result.put(id, GSON.toJson(json)));
        return result;
    }

    private static <T> void encodeStore(DefinitionType<T> type, RegistryOps<JsonElement> ops, Path root,
                                        Map<ResourceLocation, JsonElement> alreadyScanned, Map<ResourceLocation, String> out) {
        type.serverStore().all().forEach((id, value) -> {
            if (alreadyScanned.containsKey(id)) {
                return;
            }
            if (!StoryProjects.owner(type, id).toAbsolutePath().normalize().equals(root)) {
                return;
            }
            JsonElement written = storyFile(type, id, ops);
            if (written != null) {
                out.put(id, GSON.toJson(written));
            } else {
                type.codec().encodeStart(ops, value).result().ifPresent(json -> out.put(id, GSON.toJson(json)));
            }
        });
    }

    /** The definition's file in the story folder, when there is one that loads; null otherwise (a datapack's, a broken one). */
    private static <T> @Nullable JsonElement storyFile(DefinitionType<T> type, ResourceLocation id, RegistryOps<JsonElement> ops) {
        try {
            Path file = ConfigStorySource.fileFor(StoryProjects.owner(type, id), type, id);
            if (!Files.isRegularFile(file)) {
                return null;
            }
            JsonElement json = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            return type.codec().parse(ops, json).result().isPresent() ? json : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    public static void saveDefinition(ServerPlayer player, ResourceLocation typeId, ResourceLocation id, String json, Optional<String> sbtText, String language, Map<String, String> translations) {
        if (!player.hasPermissions(2)) {
            return;
        }
        DefinitionType<?> type = findType(typeId);
        if (type == null) {
            player.sendSystemMessage(Component.literal("Unknown definition type: " + typeId).withStyle(ChatFormatting.RED));
            sendSnapshot(player);
            return;
        }
        if ((sbtText.isPresent() || !translations.isEmpty()) && !ConfigStorySource.isLanguageCode(language)) {
            player.sendSystemMessage(Component.literal("Not a language code: " + language).withStyle(ChatFormatting.RED));
            sendSnapshot(player);
            return;
        }
        try {
            StoryProjects.checkWritable(root(player), type, id);
            parseAndStore(root(player), type, id, json, player.server.registryAccess());
        } catch (Exception e) {
            player.sendSystemMessage(Component.literal("Save failed for " + id + ": " + e.getMessage()).withStyle(ChatFormatting.RED));
            sendSnapshot(player);
            return;
        }
        if (sbtText.isPresent() && type == DocumentRegistries.DOCUMENTS) {
            ResourceLocation textId = id;
            DocumentDefinition doc = DocumentDefinition.CODEC.parse(RegistryOps.create(JsonOps.INSTANCE, player.server.registryAccess()), JsonParser.parseString(json)).result().orElse(null);
            if (doc != null) {
                textId = doc.contentId(id);
            }
            writeSbt(root(player), textId, language, sbtText.get());
        }
        if (!translations.isEmpty() && !writeTranslations(player, language, translations)) {
            sendSnapshot(player);
            return;
        }
        ConfigTexts.reload();
        rebuildAndSync(player.server);
        sendSnapshot(player);
    }

    public static void saveProjectSettings(ServerPlayer player, String sourceLanguage, List<String> languages, String namespace) {
        if (!player.hasPermissions(2)) {
            return;
        }
        if (!ConfigStorySource.isLanguageCode(sourceLanguage) || !languages.stream().allMatch(ConfigStorySource::isLanguageCode)) {
            player.sendSystemMessage(Component.literal("Not a language code in " + sourceLanguage + " / " + languages).withStyle(ChatFormatting.RED));
            sendSnapshot(player);
            return;
        }
        if (!StoryRenames.isStoryNamespace(namespace) && !namespace.equals(ProjectSettings.DEFAULT_NAMESPACE)) {
            player.sendSystemMessage(Component.literal("A story cannot use the namespace " + namespace).withStyle(ChatFormatting.RED));
            sendSnapshot(player);
            return;
        }
        try {
            Path projectRoot = root(player);
            StoryProjects.checkNamespace(ConfigStorySource.root(), projectRoot, namespace);
            ProjectSettings before = ProjectSettings.load(projectRoot);
            List<ValidationIssue> textIssues = new ArrayList<>();
            ConfigTexts.Texts texts = ConfigTexts.load(projectRoot, textIssues);
            String normalizedSource = sourceLanguage.toLowerCase(Locale.ROOT);
            Set<String> kept = new LinkedHashSet<>();
            for (String lang : languages) {
                kept.add(lang.toLowerCase(Locale.ROOT));
            }
            kept.add(normalizedSource);
            for (String previous : before.languages()) {
                String code = previous.toLowerCase(Locale.ROOT);
                if (!kept.contains(code)) {
                    boolean parseError = textIssues.stream().anyMatch(issue ->
                            issue.severity() == ValidationIssue.Severity.ERROR
                                    && issue.message().toLowerCase(Locale.ROOT).contains("lang/" + code + ".json"));
                    if (texts.hasContent(code) || parseError) {
                        // Never drop a language that already has translations, long texts, or a malformed lang file.
                        kept.add(code);
                    } else {
                        Files.deleteIfExists(projectRoot.resolve("lang").resolve(code + ".json"));
                    }
                }
            }
            ProjectSettings.save(projectRoot, new ProjectSettings(normalizedSource, new ArrayList<>(kept), namespace));
        } catch (IOException | IllegalArgumentException e) {
            player.sendSystemMessage(Component.literal("Could not save project settings: " + e.getMessage()).withStyle(ChatFormatting.RED));
            sendSnapshot(player);
            return;
        }
        ConfigTexts.reload();
        rebuildAndSync(player.server);
        sendSnapshot(player);
    }

    /** Where an online player stands: every quest they know, for the editor's progress layer. */
    public static void sendProgress(ServerPlayer requester, String name) {
        if (!requester.hasPermissions(2)) {
            return;
        }
        ServerPlayer player = requester.server.getPlayerList().getPlayerByName(name);
        StoryboundNetwork.sendToPlayer(requester, new DevModePayloads.Progress(name, player != null ? Quests.known(player) : Map.of()));
    }

    /** Writes one long text of the story folder (a Codex section, a boss's lore) and sends the texts to everyone. */
    public static void saveText(ServerPlayer player, ResourceLocation textId, String language, String content) {
        if (!player.hasPermissions(2)) {
            return;
        }
        if (!ConfigStorySource.isLanguageCode(language)) {
            player.sendSystemMessage(Component.literal("Not a language code: " + language).withStyle(ChatFormatting.RED));
            return;
        }
        try {
            ConfigStorySource.sbtFileFor(root(player), language, textId);
        } catch (IllegalArgumentException e) {
            player.sendSystemMessage(Component.literal(e.getMessage()).withStyle(ChatFormatting.RED));
            return;
        }
        writeSbt(root(player), textId, language, content);
        DevProjects.sendState(player);
        ConfigTexts.reload();
        for (ServerPlayer online : player.server.getPlayerList().getPlayers()) {
            StoryboundNetwork.sendToPlayer(online, new ConfigTextsPayload(ConfigTexts.current()));
        }
    }

    public static void saveTranslations(ServerPlayer player, String language, Map<String, String> translations) {
        if (!player.hasPermissions(2)) {
            return;
        }
        if (!ConfigStorySource.isLanguageCode(language)) {
            player.sendSystemMessage(Component.literal("Not a language code: " + language).withStyle(ChatFormatting.RED));
            return;
        }
        if (!writeTranslations(player, language, translations)) {
            return;
        }
        ConfigTexts.reload();
        rebuildAndSync(player.server);
        sendSnapshot(player);
    }

    /**
     * Merges the translations into {@code lang/<language>.json}. A lang file that does not parse is left alone (and
     * the save refused): writing it would drop every translation the author had in it.
     *
     * @param language already checked with {@link ConfigStorySource#isLanguageCode}
     */
    private static boolean writeTranslations(ServerPlayer player, String language, Map<String, String> newTranslations) {
        Path file = root(player).resolve("lang").resolve(language + ".json");
        Map<String, String> map;
        try {
            map = readLang(file);
        } catch (IOException e) {
            player.sendSystemMessage(Component.literal("config/storybound/lang/" + language + ".json is broken (" + e.getMessage()
                    + "); fix it first, translations were not saved").withStyle(ChatFormatting.RED));
            return false;
        }
        map.putAll(newTranslations);
        try {
            writeLang(file, map);
            return true;
        } catch (IOException e) {
            Storybound.LOGGER.warn("Storybound: could not write translations to {}: {}", file, e.getMessage());
            player.sendSystemMessage(Component.literal("Could not write " + file.getFileName() + ": " + e.getMessage()).withStyle(ChatFormatting.RED));
            return false;
        }
    }

    /** A story's lang file. */
    static Path langFile(Path root, String language) {
        return root.resolve("lang").resolve(language + ".json");
    }

    /** A lang file's keys and texts, sorted; empty when there is none. Throws when it is there but does not parse. */
    static Map<String, String> readLang(Path file) throws IOException {
        Map<String, String> map = new TreeMap<>();
        if (Files.isRegularFile(file)) {
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
                for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
                    if (entry.getValue().isJsonPrimitive()) {
                        map.put(entry.getKey(), entry.getValue().getAsString());
                    }
                }
            } catch (JsonParseException | IllegalStateException e) {
                throw new IOException(e.getMessage(), e);
            }
        }
        return map;
    }

    /** Writes a lang file, keys sorted. */
    static void writeLang(Path file, Map<String, String> translations) throws IOException {
        JsonObject output = new JsonObject();
        new TreeMap<>(translations).forEach(output::addProperty);
        Files.createDirectories(file.getParent());
        Files.writeString(file, GSON.toJson(output) + "\n", StandardCharsets.UTF_8);
    }

    private static <T> void parseAndStore(Path root, DefinitionType<T> type, ResourceLocation id, String rawJson, HolderLookup.Provider registries) throws IOException {
        JsonElement element;
        try {
            element = JsonParser.parseString(rawJson);
        } catch (JsonParseException e) {
            throw new IOException("Malformed JSON: " + e.getMessage(), e);
        }
        RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, registries);
        DataResult<T> parsed = type.codec().parse(ops, element);
        T value = parsed.getOrThrow(false, Codecs.throwing(IOException::new));
        // The codec only checks it: the file keeps what was sent, so the author's field order, written-out defaults
        // and fields the game does not know survive a save from the editor.
        Path target = ConfigStorySource.fileFor(root, type, id);
        Files.createDirectories(target.getParent());
        writeJson(target, element);
        Map<ResourceLocation, T> updated = new LinkedHashMap<>(type.serverStore().all());
        if (StoryProjects.enabled(root)) {
            updated.put(id, value);
            StoryProjects.recordOwner(type, id, root);
        }
        type.serverStore().replace(updated);
    }

    /**
     * Writes the JSON in the file's own style (its indent and line ends, two spaces and {@code \n} for a new file).
     * A file that already holds the same JSON is left alone, so git sees no change for a definition nobody edited.
     */
    static void writeJson(Path file, JsonElement json) throws IOException {
        String indent = "  ";
        String newline = "\n";
        if (Files.isRegularFile(file)) {
            String before = Files.readString(file, StandardCharsets.UTF_8);
            try {
                if (JsonParser.parseString(before).equals(json)) {
                    return;
                }
            } catch (JsonParseException e) {
                // A broken file is replaced by the definition that loads.
            }
            newline = before.contains("\r\n") ? "\r\n" : "\n";
            Matcher first = Pattern.compile("\\n([ \\t]+)\\S").matcher(before);
            if (first.find()) {
                indent = first.group(1);
            }
        }
        StringWriter out = new StringWriter();
        JsonWriter writer = new JsonWriter(out);
        writer.setIndent(indent);
        GSON.toJson(json, writer);
        writer.flush();
        Files.writeString(file, out.toString().replace("\n", newline) + newline, StandardCharsets.UTF_8);
    }

    private static void writeSbt(Path root, ResourceLocation textId, String language, String content) {
        try {
            Path file = ConfigStorySource.sbtFileFor(root, language, textId);
            Files.createDirectories(file.getParent());
            Files.writeString(file, content, StandardCharsets.UTF_8);
        } catch (IOException e) {
            Storybound.LOGGER.warn("Storybound: could not write .sbt file for {} in {}: {}", textId, language, e.getMessage());
        }
    }

    /** Gives a node a new id, with everything that names it (see {@link DevRenames}). */
    public static void renameDefinition(ServerPlayer player, ResourceLocation typeId, ResourceLocation from, ResourceLocation to) {
        if (player.hasPermissions(2)) {
            DevRenames.rename(player, typeId, from, to);
        }
    }

    /** Moves every story-folder node of one namespace to another (see {@link DevRenames#moveNamespace}). */
    public static void moveNamespace(ServerPlayer player, String from, String to) {
        if (player.hasPermissions(2)) {
            DevRenames.moveNamespace(player, from, to);
        }
    }

    /** Renames a node of a dialogue (see {@link DevRenames#renameInDialogue}). */
    public static void renameInDialogue(ServerPlayer player, ResourceLocation dialogue, String from, String to) {
        if (player.hasPermissions(2)) {
            DevRenames.renameInDialogue(player, dialogue, from, to);
        }
    }

    /** Renames a section of a Codex entry (see {@link DevRenames#renameCodexSection}). */
    public static void renameCodexSection(ServerPlayer player, ResourceLocation entry, String from, String to) {
        if (player.hasPermissions(2)) {
            DevRenames.renameCodexSection(player, entry, from, to);
        }
    }

    /** Renames a quest's stage ({@code objective} empty) or an objective of a stage (see {@link DevRenames#renameInQuest}). */
    public static void renameInQuest(ServerPlayer player, ResourceLocation quest, String stage, String objective, String to) {
        if (player.hasPermissions(2)) {
            DevRenames.renameInQuest(player, quest, stage, objective, to);
        }
    }

    public static void deleteDefinition(ServerPlayer player, ResourceLocation typeId, ResourceLocation id) {
        if (!player.hasPermissions(2)) {
            return;
        }
        DefinitionType<?> type = findType(typeId);
        if (type == null) {
            sendSnapshot(player);
            return;
        }
        try {
            StoryProjects.checkWritable(root(player), type, id);
            removeAndDelete(root(player), type, id);
            if (type == DialogueRegistries.DIALOGUES) {
                removeAndDelete(root(player), CoreDefinitions.DIALOGUE_LAYOUTS, id);
            }
        } catch (IllegalArgumentException e) {
            player.sendSystemMessage(Component.literal(e.getMessage()).withStyle(ChatFormatting.RED));
            sendSnapshot(player);
            return;
        }
        DevRenames.forgetDeleted(root(player), player.server, typeId, id);
        rebuildAndSync(player.server);
        sendSnapshot(player);
    }

    private static <T> void removeAndDelete(Path root, DefinitionType<T> type, ResourceLocation id) {
        Path target = ConfigStorySource.fileFor(root, type, id);
        try {
            Files.deleteIfExists(target);
        } catch (IOException e) {
            Storybound.LOGGER.warn("Storybound: could not delete {}: {}", target, e.getMessage());
        }
        Map<ResourceLocation, T> updated = new LinkedHashMap<>(type.serverStore().all());
        if (StoryProjects.enabled(root)) {
            updated.remove(id);
        }
        type.serverStore().replace(updated);
    }

    /** The server's KubeJS scripts as the editor shows them (see {@link DevScripts#describe}). */
    public static void sendScripts(ServerPlayer player) {
        if (player.hasPermissions(2)) {
            StoryboundNetwork.sendToPlayer(player, new DevModePayloads.Scripts(DevScripts.describe(player.server).toString()));
        }
    }

    /**
     * Writes a new script file for the handler and reloads, so KubeJS registers it at once; then the editor gets the
     * scripts and the definitions again. An existing file is never touched.
     */
    public static void createScript(ServerPlayer player, ResourceLocation hook, boolean condition) {
        if (!player.hasPermissions(2)) {
            return;
        }
        MinecraftServer server = player.server;
        String file;
        try {
            file = DevScripts.createStub(server, hook, condition ? DevScripts.Kind.CONDITION : DevScripts.Kind.ACTION);
        } catch (IOException | IllegalArgumentException e) {
            player.sendSystemMessage(Component.literal("Could not create the script: " + e.getMessage()).withStyle(ChatFormatting.RED));
            return;
        }
        player.sendSystemMessage(Component.literal("Created kubejs/server_scripts/" + file + "; reloading so KubeJS loads it").withStyle(ChatFormatting.GREEN));
        server.reloadResources(server.getPackRepository().getSelectedIds()).whenComplete((result, error) -> server.execute(() -> {
            sendScripts(player);
            sendSnapshot(player);
        }));
    }

    public static void quickAction(ServerPlayer player, String action, ResourceLocation targetId) {
        if (!player.hasPermissions(2)) {
            return;
        }
        switch (action) {
            case "quest_start" -> Quests.setStatus(player, targetId, QuestStatus.ACTIVE);
            case "quest_complete" -> Quests.setStatus(player, targetId, QuestStatus.COMPLETED);
            case "quest_reset" -> Quests.setStatus(player, targetId, null);
            // No speaker: the dialogue's own participants play it out; the player cannot be its bound NPC.
            case "dialogue_start" -> Dialogues.start(player, targetId, null);
            case "scene_play" -> dev.dzenthai.storybound.module.scene.Scenes.play(player, targetId);
            case "document_give" -> Documents.give(player, targetId, 1);
            // At the player, as if a node ran it with no "at".
            case "script_run" -> {
                try {
                    new dev.dzenthai.storybound.core.logic.action.SceneActions.RunScript(targetId, Optional.empty(), Optional.empty(), 0, Optional.empty())
                            .run(dev.dzenthai.storybound.core.logic.StoryContext.of(player));
                    player.sendSystemMessage(Component.literal("▶ Ran the script " + targetId + " at you").withStyle(ChatFormatting.GREEN));
                } catch (dev.dzenthai.storybound.core.StoryException failure) {
                    player.sendSystemMessage(failure.component().copy().withStyle(ChatFormatting.RED));
                }
            }
            case "waypoint_tp" -> {
                switch (Waypoints.teleportTo(player, targetId)) {
                    case SEARCHING -> player.sendSystemMessage(Component.translatable("storybound.dev.waypoint.searching", targetId.toString())
                            .withStyle(ChatFormatting.YELLOW));
                    case NOT_FOUND -> player.sendSystemMessage(Component.translatable("storybound.dev.waypoint.target_not_found", targetId.toString())
                            .withStyle(ChatFormatting.YELLOW));
                    case NO_SAFE_PLACE -> player.sendSystemMessage(Component.translatable("storybound.dev.waypoint.no_safe_place", targetId.toString())
                            .withStyle(ChatFormatting.YELLOW));
                    case DONE -> {}
                }
            }
            default -> {
                if (action.startsWith("tag_entity:")) {
                    String[] parts = action.split(":", 3);
                    if (parts.length == 3) {
                        try {
                            int entityId = Integer.parseInt(parts[1]);
                            String tag = parts[2];
                            Entity entity = player.serverLevel().getEntity(entityId);
                            if (entity != null && !tag.isBlank()) {
                                entity.addTag(tag);
                                player.sendSystemMessage(Component.literal("✓ Tagged entity " + entity.getName().getString() + " with: " + tag).withStyle(ChatFormatting.GREEN));
                            }
                        } catch (NumberFormatException ignored) {
                        }
                    }
                }
            }
        }
    }

    /** What is built from the loaded definitions: the triggers, the quests' events, the Codex, bosses, waypoints, NPCs. */
    public static void rebuild() {
        StoryEvents.rebuild();
        QuestEvents.rebuild();
        CodexEvents.rebuild();
        BossEvents.rebuild();
        Waypoints.rebuild();
        NpcBindings.rebuild();
        dev.dzenthai.storybound.module.world.WorldRules.rebuild();
    }

    static void rebuildAndSync(MinecraftServer server) {
        rebuild();
        dev.dzenthai.storybound.module.world.WorldRules.sweepExistingMobs(server);
        ValidationService.publish(ValidationService.validate());
        for (ServerPlayer online : server.getPlayerList().getPlayers()) {
            DefinitionSync.sendTo(online);
            Quests.sync(online);
            Waypoints.syncFull(online);
            dev.dzenthai.storybound.module.world.WorldRules.syncPlayer(online, true);
        }
    }

    static @Nullable DefinitionType<?> findType(ResourceLocation typeId) {
        for (DefinitionType<?> type : DefinitionTypes.all()) {
            if (type.id().equals(typeId)) {
                return type;
            }
        }
        return null;
    }
}

