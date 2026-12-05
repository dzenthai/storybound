package dev.dzenthai.storybound.client.dev;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.client.text.ClientConfigTexts;
import dev.dzenthai.storybound.core.state.QuestProgress;
import dev.dzenthai.storybound.core.story.StoryLinks.Edge;
import dev.dzenthai.storybound.core.story.StoryLinks.NodeKey;
import dev.dzenthai.storybound.core.story.StoryLinks.ScriptFile;
import dev.dzenthai.storybound.core.story.StoryLinks.ScriptListener;
import dev.dzenthai.storybound.core.story.StoryLinks;
import dev.dzenthai.storybound.core.text.ConfigTexts;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.locale.Language;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * The dev mode's copy of the story: every definition as JSON from the server's last snapshot (including server-only
 * types), the validator's issues, the story's languages, and texts typed in the editor but not yet sent.
 */
public final class ClientDevStore {
    public static final ResourceLocation TYPE_QUEST = StoryLinks.QUEST;
    public static final ResourceLocation TYPE_DIALOGUE = StoryLinks.DIALOGUE;
    public static final ResourceLocation TYPE_NPC = StoryLinks.NPC;
    public static final ResourceLocation TYPE_DOCUMENT = StoryLinks.DOCUMENT;
    public static final ResourceLocation TYPE_WAYPOINT = StoryLinks.WAYPOINT;
    public static final ResourceLocation TYPE_BOSS = StoryLinks.BOSS;
    public static final ResourceLocation TYPE_CODEX = StoryLinks.CODEX;
    public static final ResourceLocation TYPE_EVENT = StoryLinks.EVENT;
    public static final ResourceLocation TYPE_FLAG = Storybound.id("flag");
    public static final ResourceLocation TYPE_CHAPTER = Storybound.id("chapter");
    public static final ResourceLocation TYPE_DIALOGUE_LAYOUT = Storybound.id("dialogue_layout");
    /** A KubeJS script block. */
    public static final ResourceLocation TYPE_SCRIPT = StoryLinks.SCRIPT;
    /** A script of vanilla commands. */
    public static final ResourceLocation TYPE_VANILLA_SCRIPT = StoryLinks.VANILLA_SCRIPT;
    public static final ResourceLocation TYPE_SCENE = StoryLinks.SCENE;
    public static final ResourceLocation TYPE_PHRASES = StoryLinks.PHRASES;
    public static final ResourceLocation TYPE_WORLD_RULE = StoryLinks.WORLD_RULE;

    private static volatile Map<ResourceLocation, Map<ResourceLocation, String>> definitions = Map.of();
    private static volatile List<String> issues = List.of();
    private static volatile String sourceLanguage = "en_us";
    private static volatile List<String> languages = List.of("en_us", "ru_ru");
    private static volatile String namespace = Storybound.MOD_ID;
    private static String activeLanguage = "en_us";
    private static final Map<String, Map<String, String>> pendingTranslations = new LinkedHashMap<>();
    private static @Nullable Runnable listener;

    private ClientDevStore() {}

    public record Project(String id, String title, boolean enabled) {}
    private static String projectId = "";
    private static List<Project> projects = List.of();
    private static ConfigTexts.Texts editorTexts;
    private static Consumer<Boolean> projectActionListener;
    private record Drafts(Map<ResourceLocation, Map<ResourceLocation, String>> definitions,
                          Map<String, Map<String, String>> translations, String language) {}
    private static final Map<String, Drafts> PROJECT_DRAFTS = new LinkedHashMap<>();

    public static String projectId() { return projectId; }
    public static void setProjectActionListener(Consumer<Boolean> listener) {
        projectActionListener = listener;
    }

    public static void projectActionFinished(boolean success) {
        if (projectActionListener != null) {
            projectActionListener.accept(success);
        }
    }

    public static List<Project> projects() { return projects; }
    public static String projectTitle() {
        return projects.stream().filter(project -> project.id().equals(projectId)).findFirst().map(Project::title).orElse(namespace);
    }

    public static void setProject(String id, String json, ConfigTexts.Texts texts) {
        if (!projectId.equals(id)) {
            PROJECT_DRAFTS.put(projectId, new Drafts(new LinkedHashMap<>(DRAFTS), new LinkedHashMap<>(pendingTranslations), activeLanguage));
            DRAFTS.clear();
            pendingTranslations.clear();
            Drafts saved = PROJECT_DRAFTS.get(id);
            if (saved != null) {
                DRAFTS.putAll(saved.definitions());
                pendingTranslations.putAll(saved.translations());
                activeLanguage = saved.language();
            }
            definitions = Map.of();
            onServer = Map.of();
            projectOptions = "{}";
            projectId = id;
            synchronized (PENDING) {
                PENDING.clear();
            }
        }
        List<Project> next = new ArrayList<>();
        for (JsonElement element : JsonParser.parseString(json).getAsJsonArray()) {
            JsonObject project = element.getAsJsonObject();
            next.add(new Project(project.get("id").getAsString(), project.get("title").getAsString(), project.get("enabled").getAsBoolean()));
        }
        projects = List.copyOf(next);
        editorTexts = texts;
    }

    static ConfigTexts.Texts editorTexts() {
        return editorTexts == null ? ClientConfigTexts.texts() : editorTexts;
    }

    public static Optional<String> document(ResourceLocation id, String language) {
        return Optional.ofNullable(editorTexts().documents().getOrDefault(language, Map.of()).get(id));
    }

    static String translation(String key, String language) {
        String value = editorTexts().translations().getOrDefault(language, Map.of()).get(key);
        if (value == null) {
            value = editorTexts().translations().getOrDefault(sourceLanguage, Map.of()).get(key);
        }
        return value;
    }

    public static void clearProjects() {
        projectId = "";
        projects = List.of();
        editorTexts = null;
        DRAFTS.clear();
        pendingTranslations.clear();
        PROJECT_DRAFTS.clear();
        synchronized (PENDING) {
            PENDING.clear();
            sent = 0;
            received = 0;
        }
        definitions = Map.of();
        onServer = Map.of();
        projectOptions = "{}";
        listener = null;
        projectActionListener = null;
        namespace = Storybound.MOD_ID;
        sourceLanguage = "en_us";
        languages = List.of("en_us", "ru_ru");
        activeLanguage = "en_us";
        issues = List.of();
        serverLists = Map.of();
        progressPlayer = "";
        progress = Map.of();
        scripts = Scripts.UNKNOWN;
        scriptBlocks = Map.of();
        derivedScripts = Set.of();
    }


    /**
     * Definitions being filled in, which the server would refuse (a new NPC before it is told who it is): kept here
     * over every snapshot until they load, then sent.
     */
    private static final Map<ResourceLocation, Map<ResourceLocation, String>> DRAFTS = new LinkedHashMap<>();
    /** The ids the last snapshot had: a draft the server never got is deleted here alone. */
    private static volatile Map<ResourceLocation, java.util.Set<ResourceLocation>> onServer = Map.of();

    public static void putDraft(ResourceLocation type, ResourceLocation id, String json) {
        DRAFTS.computeIfAbsent(type, k -> new LinkedHashMap<>()).put(id, json);
        putLocal(type, id, json);
    }

    public static void dropDraft(ResourceLocation type, ResourceLocation id) {
        Map<ResourceLocation, String> drafts = DRAFTS.get(type);
        if (drafts != null) {
            drafts.remove(id);
        }
    }

    public static boolean isDraft(ResourceLocation type, ResourceLocation id) {
        return DRAFTS.getOrDefault(type, Map.of()).containsKey(id);
    }

    public static boolean onServer(ResourceLocation type, ResourceLocation id) {
        return onServer.getOrDefault(type, java.util.Set.of()).contains(id);
    }

    public static void setSnapshot(Map<ResourceLocation, Map<ResourceLocation, String>> newDefinitions, List<String> newIssues, String srcLang, List<String> langs) {
        setSnapshot(newDefinitions, newIssues, srcLang, langs, received);
    }

    /** @param received how many of this editor's requests the server had when it took the snapshot (see {@link #PENDING}) */
    public static void setSnapshot(Map<ResourceLocation, Map<ResourceLocation, String>> newDefinitions, List<String> newIssues, String srcLang, List<String> langs,
                                   int received) {
        ClientDevStore.received = received;
        Map<ResourceLocation, java.util.Set<ResourceLocation>> known = new LinkedHashMap<>();
        newDefinitions.forEach((type, map) -> known.put(type, java.util.Set.copyOf(map.keySet())));
        onServer = known;
        Map<ResourceLocation, Map<ResourceLocation, String>> copy = new LinkedHashMap<>();
        newDefinitions.forEach((type, map) -> {
            Map<ResourceLocation, String> withDrafts = new LinkedHashMap<>(map);
            withDrafts.putAll(DRAFTS.getOrDefault(type, Map.of()));
            copy.put(type, Collections.unmodifiableMap(withDrafts));
        });
        DRAFTS.forEach((type, drafts) -> copy.putIfAbsent(type, Collections.unmodifiableMap(new LinkedHashMap<>(drafts))));
        definitions = Collections.unmodifiableMap(withPending(copy, received));
        refreshDerivedScripts();
        issues = List.copyOf(newIssues);
        sourceLanguage = srcLang;
        languages = List.copyOf(langs);
        if (!languages.contains(activeLanguage) && !languages.isEmpty()) {
            activeLanguage = languages.contains(srcLang) ? srcLang : languages.get(0);
        }
        Runnable callback = listener;
        if (callback != null) {
            callback.run();
        }
    }

    public static void setListener(@Nullable Runnable callback) {
        listener = callback;
    }

    /** The story's namespace (the project's setting), where new nodes are made. */
    public static void setNamespace(String value) {
        namespace = value;
    }

    public static String namespace() {
        return namespace;
    }

    private static volatile String projectOptions = "{}";

    /** The story's preferences of {@code project.json} (difficulty, tracking), as written, for the settings window. */
    public static void setProjectOptions(String json) {
        projectOptions = json;
    }

    static JsonObject projectOptions() {
        return parseObject(projectOptions);
    }

    private static volatile Map<String, List<String>> serverLists = Map.of();

    /** Ids only the server knows (advancements, loot tables), sent with the snapshot for the pickers. */
    public static void setServerLists(Map<String, List<String>> lists) {
        Map<String, List<String>> copy = new LinkedHashMap<>();
        lists.forEach((kind, ids) -> copy.put(kind, List.copyOf(ids)));
        serverLists = Collections.unmodifiableMap(copy);
    }

    public static List<String> serverList(String kind) {
        return serverLists.getOrDefault(kind, List.of());
    }

    /** A new node's id, in the story's namespace. */
    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(namespace, path);
    }

    public static String sourceLanguage() {
        return sourceLanguage;
    }

    public static List<String> languages() {
        return languages;
    }

    /** Updates the local language list at once when adding or removing a language, before the server snapshot arrives. */
    public static void setLanguagesLocal(List<String> next) {
        languages = List.copyOf(next);
    }

    /** Whether {@code language} has any saved or pending translations or long texts in the edited story. */
    public static boolean hasLanguageContent(String language) {
        String code = language.toLowerCase(Locale.ROOT);
        if (editorTexts().hasContent(code)) {
            return true;
        }
        Map<String, String> pending = pendingTranslations.get(code);
        return pending != null && pending.values().stream().anyMatch(v -> v != null && !v.isBlank());
    }

    /** Only non-source languages with no translations or texts yet can be removed from the story. */
    public static boolean canRemoveLanguage(String language) {
        return !language.equalsIgnoreCase(sourceLanguage) && !hasLanguageContent(language);
    }

    public static String activeLanguage() {
        return activeLanguage;
    }

    public static void setActiveLanguage(String lang) {
        activeLanguage = lang;
    }

    public static Map<String, String> pendingTranslationsFor(String language) {
        return pendingTranslations.computeIfAbsent(language, k -> new LinkedHashMap<>());
    }

    public static void clearPendingTranslations(String language) {
        pendingTranslations.remove(language);
    }

    public static String canonicalKey(ResourceLocation type, ResourceLocation id, String fieldOrPath) {
        String cleanType = type.getPath();
        return id.getNamespace() + "." + cleanType + "." + id.getPath().replace('/', '.') + "." + fieldOrPath;
    }

    public static Map<ResourceLocation, Map<ResourceLocation, String>> all() {
        return definitions;
    }

    /** Script blocks include those derived from the server's scripts (see {@link #isDerivedScript}). */
    public static Map<ResourceLocation, String> byType(ResourceLocation type) {
        return type.equals(TYPE_SCRIPT) ? scriptBlocks : definitions.getOrDefault(type, Map.of());
    }

    public static @Nullable String getJson(ResourceLocation type, ResourceLocation id) {
        return byType(type).get(id);
    }

    /**
     * Writes made here and sent, which the server has not answered yet. The server takes the editor's requests one
     * after another and answers each with a whole snapshot; while several are on their way, the snapshots in between
     * show the server before the later ones, and laid straight over the editor they undid its own writes for a moment:
     * a new node stood far away in the automatic layout (its chapter came back old), nodes deleted quickly lined up
     * before vanishing, an undone or redone delete blinked. Telling them apart by content cannot work (an undo writes
     * back what an older snapshot already had), so they are counted: the editor numbers every request it sends
     * ({@link #sending}), the server says in each snapshot how many it had ({@code received}), and a write here stays
     * over the snapshots until the server has had the request sent after it. Then the server's copy is the truth again,
     * the write taken, or refused. {@link #PENDING_MS} is only a safety net, for a request never sent.
     */
    private record Pending(@Nullable String json, int request, long since) {}

    private static final Map<ResourceLocation, Map<ResourceLocation, Pending>> PENDING = new LinkedHashMap<>();
    private static final long PENDING_MS = 15000;
    /** The editor's requests sent, and how many of them the server had at its last snapshot. */
    private static int sent;
    private static volatile int received;

    /** One more request on its way to the server ({@code DevRequests.send}). */
    static void sending() {
        synchronized (PENDING) {
            sent++;
        }
    }

    /** A write here, answered by the request sent next (the callers write first, then send). */
    private static void pending(ResourceLocation type, ResourceLocation id, @Nullable String json) {
        synchronized (PENDING) {
            PENDING.computeIfAbsent(type, key -> new LinkedHashMap<>()).put(id, new Pending(json, sent + 1, System.currentTimeMillis()));
        }
    }

    /** The snapshot's definitions with the writes the server has not answered yet laid over them; the answered ones go. */
    private static Map<ResourceLocation, Map<ResourceLocation, String>> withPending(Map<ResourceLocation, Map<ResourceLocation, String>> copy,
                                                                                    int received) {
        long now = System.currentTimeMillis();
        Map<ResourceLocation, Map<ResourceLocation, String>> result = new LinkedHashMap<>(copy);
        synchronized (PENDING) {
            PENDING.forEach((type, writes) -> writes.entrySet().removeIf(entry -> {
                Pending write = entry.getValue();
                if (received >= write.request() || now - write.since() > PENDING_MS) {
                    return true;
                }
                Map<ResourceLocation, String> map = new LinkedHashMap<>(result.getOrDefault(type, Map.of()));
                if (write.json() == null) {
                    map.remove(entry.getKey());
                } else {
                    map.put(entry.getKey(), write.json());
                }
                result.put(type, Collections.unmodifiableMap(map));
                return false;
            }));
            PENDING.values().removeIf(Map::isEmpty);
        }
        return result;
    }

    /** Forgets a definition here at once (its deletion is on the way to the server). */
    public static void removeLocal(ResourceLocation type, ResourceLocation id) {
        pending(type, id, null);
        Map<ResourceLocation, Map<ResourceLocation, String>> immutable = new LinkedHashMap<>();
        definitions.forEach((t, map) -> {
            Map<ResourceLocation, String> copy = new LinkedHashMap<>(map);
            if (t.equals(type)) {
                copy.remove(id);
            }
            immutable.put(t, Collections.unmodifiableMap(copy));
        });
        definitions = Collections.unmodifiableMap(immutable);
        refreshDerivedScripts();
    }

    public static void putLocal(ResourceLocation type, ResourceLocation id, String json) {
        pending(type, id, json);
        Map<ResourceLocation, Map<ResourceLocation, String>> copy = new LinkedHashMap<>();
        definitions.forEach((t, map) -> copy.put(t, new LinkedHashMap<>(map)));
        copy.computeIfAbsent(type, k -> new LinkedHashMap<>()).put(id, json);
        Map<ResourceLocation, Map<ResourceLocation, String>> immutable = new LinkedHashMap<>();
        copy.forEach((t, map) -> immutable.put(t, Collections.unmodifiableMap(map)));
        definitions = Collections.unmodifiableMap(immutable);
        refreshDerivedScripts();
    }

    public static List<String> issues() {
        return issues;
    }

    public static List<String> issuesFor(ResourceLocation type, ResourceLocation id) {
        String needle = type + " " + id + ":";
        List<String> found = new java.util.ArrayList<>();
        // A draft first: it is not in the game at all yet.
        String draft = DRAFTS.getOrDefault(type, Map.of()).get(id);
        if (draft != null) {
            found.add(DevUi.str("draft.issue", DevChecks.problem(type, parseObject(draft)).map(DevChecks::shorten).orElse("")));
        }
        issues.stream().filter(line -> line.contains(needle)).forEach(found::add);
        return found;
    }

    public static JsonObject parseObject(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return new JsonObject();
        }
        try {
            JsonElement parsed = JsonParser.parseString(raw);
            return parsed.isJsonObject() ? parsed.getAsJsonObject() : new JsonObject();
        } catch (Exception e) {
            return new JsonObject();
        }
    }

    public static @Nullable String getKey(JsonObject obj, String field) {
        if (!obj.has(field)) {
            return null;
        }
        JsonElement el = obj.get(field);
        if (el.isJsonPrimitive()) {
            return el.getAsString();
        }
        if (el.isJsonObject()) {
            JsonObject textObj = el.getAsJsonObject();
            if (textObj.has("key") && textObj.get("key").isJsonPrimitive()) {
                return textObj.get("key").getAsString();
            }
        }
        return null;
    }

    /** Resolves a translation key or literal text against pending edits, story translations, and Minecraft's language. */
    public static String resolveText(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        Map<String, String> pending = pendingTranslations.get(activeLanguage);
        if (pending != null && pending.containsKey(raw)) {
            return pending.get(raw);
        }
        String translated = translation(raw, activeLanguage);
        if (translated != null) {
            return translated;
        }
        if (Language.getInstance().has(raw)) {
            return Language.getInstance().getOrDefault(raw);
        }
        return raw;
    }

    public static String readStoryText(JsonObject obj, String field, String fallback) {
        return readStoryText(obj, field, fallback, activeLanguage);
    }

    public static String readStoryText(JsonObject obj, String field, String fallback, String language) {
        if (!obj.has(field)) {
            return fallback;
        }
        JsonElement el = obj.get(field);
        String raw = null;
        if (el.isJsonPrimitive()) {
            raw = el.getAsString();
        } else if (el.isJsonObject()) {
            JsonObject textObj = el.getAsJsonObject();
            if (textObj.has("literal") && textObj.get("literal").isJsonPrimitive()) {
                return textObj.get("literal").getAsString();
            }
            if (textObj.has("key") && textObj.get("key").isJsonPrimitive()) {
                raw = textObj.get("key").getAsString();
            }
        }
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        Map<String, String> pending = pendingTranslations.get(language);
        if (pending != null && pending.containsKey(raw)) {
            return pending.get(raw);
        }
        String translated = translation(raw, language);
        if (translated != null) {
            return translated;
        }
        if (Language.getInstance().has(raw)) {
            return Language.getInstance().getOrDefault(raw);
        }
        return raw;
    }

    public static boolean isBuggySharedKey(@Nullable String key) {
        if (key == null || key.isBlank()) {
            return false;
        }
        if (key.startsWith("storybound.custom.")) {
            String[] parts = key.split("\\.");
            if (parts.length == 4) {
                try {
                    int hash = Integer.parseInt(parts[3]);
                    if (hash == Math.abs(parts[2].hashCode())) {
                        return true;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return false;
    }

    public static String generateUniqueKey(String field) {
        return "storybound.custom." + field + "." + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }

    public static void writeStoryText(JsonObject obj, String field, String value) {
        String existingKey = getKey(obj, field);
        if (existingKey == null || existingKey.isBlank() || isBuggySharedKey(existingKey)) {
            existingKey = generateUniqueKey(field);
            obj.addProperty(field, existingKey);
        }
        writeStoryText(obj, field, value, existingKey);
    }

    public static void writeStoryText(JsonObject obj, String field, String value, String key) {
        String useKey = getKey(obj, field);
        if (useKey == null || useKey.isBlank() || isBuggySharedKey(useKey) || (key != null && !key.isBlank() && !key.equals(useKey) && !isBuggySharedKey(key) && useKey.startsWith("storybound.custom."))) {
            useKey = (key != null && !key.isBlank() && !isBuggySharedKey(key)) ? key : generateUniqueKey(field);
            obj.addProperty(field, useKey);
        }
        pendingTranslationsFor(activeLanguage).put(useKey, value);
    }

    /**
     * A text in a list of texts ({@code say}: one of several lines), as {@link #readStoryText} reads one in a field.
     */
    public static String readStoryTextAt(JsonArray array, int index, String language) {
        JsonObject holder = new JsonObject();
        holder.add("text", array.get(index));
        return readStoryText(holder, "text", "", language);
    }

    /** Writes a text in a list of texts under its key, or {@code key} when it has none yet, as {@link #writeStoryText}. */
    public static void writeStoryTextAt(JsonArray array, int index, String value, String key) {
        JsonObject holder = new JsonObject();
        holder.add("text", array.get(index));
        writeStoryText(holder, "text", value, key);
        array.set(index, holder.get("text"));
    }

    public static boolean hasTranslation(String key, String language) {
        Map<String, String> pending = pendingTranslations.get(language);
        if (pending != null && pending.containsKey(key)) {
            return !pending.get(key).isBlank();
        }
        String raw = editorTexts().translations().getOrDefault(language, Map.of()).get(key);
        return raw != null && !raw.isBlank();
    }

    public static int missingTranslationCount(String language) {
        if (language.equalsIgnoreCase(sourceLanguage)) {
            return 0;
        }
        Map<String, String> srcMap = editorTexts().translations().get(sourceLanguage);
        if (srcMap == null || srcMap.isEmpty()) {
            return 0;
        }
        int missing = 0;
        for (String key : srcMap.keySet()) {
            if (!hasTranslation(key, language)) {
                missing++;
            }
        }
        return missing;
    }

    public static boolean isNodeFullyTranslated(NodeKey key, JsonObject obj, String language) {
        if (language.equalsIgnoreCase(sourceLanguage)) {
            return true;
        }
        if (obj.has("title")) {
            String k = getKey(obj, "title");
            if (k != null && !hasTranslation(k, language)) {
                return false;
            }
        }
        if (obj.has("name")) {
            String k = getKey(obj, "name");
            if (k != null && !hasTranslation(k, language)) {
                return false;
            }
        }
        if (obj.has("description")) {
            String k = getKey(obj, "description");
            if (k != null && !hasTranslation(k, language)) {
                return false;
            }
        }
        if (obj.has("lore")) {
            String k = getKey(obj, "lore");
            if (k != null && !hasTranslation(k, language)) {
                return false;
            }
        }
        if (key.type().equals(TYPE_DOCUMENT)) {
            if (document(key.id(), language).isEmpty()) {
                return false;
            }
        }
        if (key.type().equals(TYPE_QUEST)) {
            if (obj.has("stages") && obj.get("stages").isJsonArray()) {
                for (JsonElement el : obj.getAsJsonArray("stages")) {
                    if (el.isJsonObject()) {
                        JsonObject st = el.getAsJsonObject();
                        if (st.has("log")) {
                            String k = getKey(st, "log");
                            if (k != null && !hasTranslation(k, language)) {
                                return false;
                            }
                        }
                    }
                }
            }
        }
        if (key.type().equals(TYPE_DIALOGUE)) {
            if (obj.has("nodes") && obj.get("nodes").isJsonObject()) {
                for (Map.Entry<String, JsonElement> entry : obj.getAsJsonObject("nodes").entrySet()) {
                    if (entry.getValue().isJsonObject()) {
                        JsonObject dNode = entry.getValue().getAsJsonObject();
                        if (dNode.has("text")) {
                            String k = getKey(dNode, "text");
                            if (k != null && !hasTranslation(k, language)) {
                                return false;
                            }
                        }
                        if (dNode.has("options") && dNode.get("options").isJsonArray()) {
                            for (JsonElement rEl : dNode.getAsJsonArray("options")) {
                                if (rEl.isJsonObject()) {
                                    JsonObject resp = rEl.getAsJsonObject();
                                    if (resp.has("text")) {
                                        String k = getKey(resp, "text");
                                        if (k != null && !hasTranslation(k, language)) {
                                            return false;
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return true;
    }

    // --- a player's progress, for the map's progress layer

    private static volatile String progressPlayer = "";
    private static volatile Map<ResourceLocation, QuestProgress> progress = Map.of();

    public static void setProgress(String player, Map<ResourceLocation, QuestProgress> quests) {
        progressPlayer = player;
        progress = Map.copyOf(quests);
    }

    /** Whether the server answered for that player yet. */
    static boolean hasProgress(String player) {
        return player.equals(progressPlayer);
    }

    /** The player's progress in the quest; null when they do not know it. */
    static @Nullable QuestProgress progress(String player, ResourceLocation quest) {
        return player.equals(progressPlayer) ? progress.get(quest) : null;
    }

    // --- KubeJS scripts on the server

    /**
     * The server's scripts, from the last answer to a request.
     *
     * @param known whether the server answered yet
     */
    public record Scripts(boolean known, boolean kubejs, String folder, Set<String> actions, Set<String> conditions, Map<String, ScriptFile> files) {
        static final Scripts UNKNOWN = new Scripts(false, false, "", Set.of(), Set.of(), Map.of());
    }

    /** Where a script block stands, for its card and its inspector. */
    public enum ScriptState { UNKNOWN, NO_KUBEJS, NO_FILE, FILE_MISSING, NOT_REGISTERED, READY }

    private static volatile Scripts scripts = Scripts.UNKNOWN;

    /** Whether the server has KubeJS: only then are KubeJS script blocks, the "KubeJS" logic and an NPC's "custom" offered. */
    public static boolean kubejs() {
        return scripts.known() && scripts.kubejs();
    }

    public static Scripts scripts() {
        return scripts;
    }

    public static void setScripts(String json) {
        JsonObject root = parseObject(json);
        Map<String, ScriptFile> files = new LinkedHashMap<>();
        if (root.has("files") && root.get("files").isJsonArray()) {
            for (JsonElement element : root.getAsJsonArray("files")) {
                JsonObject file = element.getAsJsonObject();
                List<ScriptListener> listeners = new ArrayList<>();
                if (file.has("listeners")) {
                    file.getAsJsonArray("listeners").forEach(listener -> listeners.add(new ScriptListener(
                            listener.getAsJsonObject().get("event").getAsString(), listener.getAsJsonObject().get("id").getAsString())));
                }
                // @storybound leads_to comments, as (type, id) pairs.
                List<ScriptListener> leadsTo = new ArrayList<>();
                if (file.has("leads_to")) {
                    file.getAsJsonArray("leads_to").forEach(lead -> leadsTo.add(new ScriptListener(
                            lead.getAsJsonObject().get("type").getAsString(), lead.getAsJsonObject().get("id").getAsString())));
                }
                String path = file.get("path").getAsString();
                files.put(path, new ScriptFile(path, strings(file, "actions"), strings(file, "conditions"), listeners, strings(file, "ids"), leadsTo));
            }
        }
        scripts = new Scripts(true, root.has("kubejs") && root.get("kubejs").getAsBoolean(), root.has("folder") ? root.get("folder").getAsString() : "",
                Set.copyOf(strings(root, "actions")), Set.copyOf(strings(root, "conditions")), files);
        refreshDerivedScripts();
        Runnable callback = listener;
        if (callback != null) {
            callback.run();
        }
    }

    private static List<String> strings(JsonObject object, String field) {
        List<String> values = new ArrayList<>();
        if (object.has(field) && object.get(field).isJsonArray()) {
            object.getAsJsonArray(field).forEach(value -> values.add(value.getAsString()));
        }
        return values;
    }

    /** Script blocks: those with a file and those derived from the scripts. */
    private static volatile Map<ResourceLocation, String> scriptBlocks = Map.of();
    private static volatile Set<ResourceLocation> derivedScripts = Set.of();

    /**
     * A block without a file of its own, standing for a handler the server's scripts register that no block stands
     * for, so every handler shows on the canvas without writing a block. Saving it (a title, {@code leads_to}) writes
     * its file; deleting it means deleting the handler from the script.
     */
    public static boolean isDerivedScript(ResourceLocation id) {
        return derivedScripts.contains(id);
    }

    private static void refreshDerivedScripts() {
        Map<ResourceLocation, String> blocks = definitions.getOrDefault(TYPE_SCRIPT, Map.of());
        Set<String> covered = new LinkedHashSet<>();
        Map<ResourceLocation, String> merged = new LinkedHashMap<>();
        blocks.forEach((id, raw) -> {
            JsonObject json = parseObject(raw);
            ResourceLocation hook = json.has("hook") && json.get("hook").isJsonPrimitive() ? ResourceLocation.tryParse(json.get("hook").getAsString()) : null;
            // A hidden block still covers its handler, so no block is derived for it either.
            covered.add((hook != null ? hook : id).toString());
            boolean hidden = json.has("hidden") && json.get("hidden").isJsonPrimitive() && json.get("hidden").getAsBoolean();
            if (!hidden) {
                merged.put(id, raw);
            }
        });
        Set<ResourceLocation> derived = new LinkedHashSet<>();
        Set<String> referenced = null;
        for (ScriptFile file : scripts.files().values()) {
            List<String> handlers = new ArrayList<>(file.actions());
            handlers.addAll(file.conditions());
            for (String handler : handlers) {
                ResourceLocation id = ResourceLocation.tryParse(handler);
                if (id == null || covered.contains(handler) || merged.containsKey(id)) {
                    continue;
                }
                // Only this story's handlers, and those it uses (such a block could be hidden in one story only, a
                // block's id being one story's).
                if (!id.getNamespace().equals(namespace)) {
                    if (referenced == null) {
                        referenced = referencedHandlers();
                    }
                    if (!referenced.contains(handler)) {
                        continue;
                    }
                }
                if (covered.add(handler)) {
                    JsonObject json = new JsonObject();
                    json.addProperty("file", file.path());
                    merged.put(id, json.toString());
                    derived.add(id);
                }
            }
        }
        scriptBlocks = Collections.unmodifiableMap(merged);
        derivedScripts = Set.copyOf(derived);
    }

    /** The handlers the story's definitions run or check: the {@code id} of each action or condition "Script" ({@code kubejs}). */
    private static Set<String> referencedHandlers() {
        Set<String> handlers = new java.util.HashSet<>();
        definitions.forEach((type, map) -> {
            if (!type.equals(TYPE_SCRIPT)) {
                map.values().forEach(raw -> {
                    if (raw.contains("kubejs")) {
                        collectHandlers(parseObject(raw), handlers);
                    }
                });
            }
        });
        return handlers;
    }

    private static void collectHandlers(JsonElement element, Set<String> handlers) {
        if (element instanceof JsonObject object) {
            if (object.get("type") instanceof com.google.gson.JsonPrimitive type
                    && (type.getAsString().equals("kubejs") || type.getAsString().equals("storybound:kubejs"))
                    && object.get("id") instanceof com.google.gson.JsonPrimitive id) {
                handlers.add(id.getAsString());
            }
            object.entrySet().forEach(entry -> collectHandlers(entry.getValue(), handlers));
        } else if (element instanceof com.google.gson.JsonArray array) {
            array.forEach(item -> collectHandlers(item, handlers));
        }
    }

    /** The handler a script block stands for: its {@code hook}, or the block's own id. */
    public static ResourceLocation scriptHook(ResourceLocation script) {
        JsonObject json = parseObject(getJson(TYPE_SCRIPT, script));
        ResourceLocation hook = json.has("hook") && json.get("hook").isJsonPrimitive() ? ResourceLocation.tryParse(json.get("hook").getAsString()) : null;
        return hook != null ? hook : script;
    }

    public static @Nullable String scriptFile(ResourceLocation script) {
        JsonObject json = parseObject(getJson(TYPE_SCRIPT, script));
        return json.has("file") && json.get("file").isJsonPrimitive() && !json.get("file").getAsString().isBlank() ? json.get("file").getAsString() : null;
    }

    /** Whether the server's scripts register the block's handler now: deleting such a block only hides it. */
    public static boolean scriptRegistered(ResourceLocation script) {
        String hook = scriptHook(script).toString();
        return scripts.actions().contains(hook) || scripts.conditions().contains(hook);
    }

    public static ScriptState scriptState(ResourceLocation script) {
        Scripts known = scripts;
        String file = scriptFile(script);
        if (!known.known()) {
            return ScriptState.UNKNOWN;
        }
        if (!known.kubejs()) {
            return ScriptState.NO_KUBEJS;
        }
        if (file == null) {
            return ScriptState.NO_FILE;
        }
        if (!known.files().containsKey(file)) {
            return ScriptState.FILE_MISSING;
        }
        String hook = scriptHook(script).toString();
        return known.actions().contains(hook) || known.conditions().contains(hook) ? ScriptState.READY : ScriptState.NOT_REGISTERED;
    }

    /** Every link between the definitions, the server's scripts included (see {@link StoryLinks}). */
    public static List<Edge> collectEdges() {
        return StoryLinks.collect(new StoryLinks.Source() {
            @Override
            public Map<ResourceLocation, String> byType(ResourceLocation type) {
                return ClientDevStore.byType(type);
            }

            @Override
            public @Nullable ScriptFile scriptFile(String path) {
                return scripts.files().get(path);
            }
        });
    }
}

