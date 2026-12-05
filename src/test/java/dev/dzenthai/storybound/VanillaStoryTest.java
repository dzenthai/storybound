package dev.dzenthai.storybound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Integrity checks for the bundled vanilla story: valid JSON everywhere, complete RU/EN translation parity, no
 * missing or orphan {@code vanilla.*} keys, and matching RU/EN {@code .sbt} documents.
 */
final class VanillaStoryTest {
    private static final Path ROOT = root();

    private static Path root() {
        try {
            return Path.of(Objects.requireNonNull(
                    VanillaStoryTest.class.getResource("/storybound_stories/vanilla/project.json"),
                    "storybound_stories/vanilla/project.json").toURI()).getParent();
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void everyJsonFileParsesCleanly() throws IOException {
        List<Path> jsonFiles = filesWithExtension(ROOT, ".json");
        assertFalse(jsonFiles.isEmpty(), "bundled vanilla story has JSON files");
        for (Path file : jsonFiles) {
            JsonElement parsed = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            assertTrue(parsed.isJsonObject(), file + " must be a JSON object");
        }
    }

    @Test
    void langFilesHaveNoDuplicatesAndMatchKeys() throws IOException {
        for (String language : List.of("en_us", "ru_ru")) {
            List<String> twice = new ArrayList<>();
            Set<String> seen = new LinkedHashSet<>();
            for (String key : langKeys(language)) {
                if (!seen.add(key)) {
                    twice.add(key);
                }
            }
            assertEquals(List.of(), twice, language + " has duplicate keys");
        }
        Set<String> english = new TreeSet<>(langKeys("en_us"));
        Set<String> russian = new TreeSet<>(langKeys("ru_ru"));
        Set<String> onlyEnglish = new TreeSet<>(english);
        onlyEnglish.removeAll(russian);
        Set<String> onlyRussian = new TreeSet<>(russian);
        onlyRussian.removeAll(english);
        assertEquals(Set.of(), onlyEnglish, "keys only in en_us");
        assertEquals(Set.of(), onlyRussian, "keys only in ru_ru");
    }

    @Test
    void everyReferencedVanillaKeyIsTranslatedAndNoUnusedKeysRemain() throws IOException {
        Set<String> referenced = new TreeSet<>();
        Path langDir = ROOT.resolve("lang");
        for (Path file : filesWithExtension(ROOT, ".json")) {
            if (file.startsWith(langDir) || file.getFileName().toString().equals("project.json")) {
                continue;
            }
            collectVanillaKeys(JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)), referenced);
        }
        Set<String> defined = new TreeSet<>(langKeys("en_us"));
        Set<String> missing = new TreeSet<>(referenced);
        missing.removeAll(defined);
        Set<String> unused = new TreeSet<>(defined);
        unused.removeAll(referenced);
        assertEquals(Set.of(), missing, "referenced vanilla.* keys missing from lang");
        assertEquals(Set.of(), unused, "unused vanilla.* keys in lang");
    }

    @Test
    void englishAndRussianSbtTextsMatch() throws IOException {
        Path enDir = ROOT.resolve("texts/en_us");
        Path ruDir = ROOT.resolve("texts/ru_ru");
        Set<String> enTexts = relativeSbtPaths(enDir);
        Set<String> ruTexts = relativeSbtPaths(ruDir);
        assertFalse(enTexts.isEmpty(), "vanilla story ships .sbt texts");
        assertEquals(enTexts, ruTexts, "en_us and ru_ru .sbt files must match");
        for (String rel : enTexts) {
            assertFalse(Files.readString(enDir.resolve(rel), StandardCharsets.UTF_8).isBlank(), "en_us/" + rel + " is blank");
            assertFalse(Files.readString(ruDir.resolve(rel), StandardCharsets.UTF_8).isBlank(), "ru_ru/" + rel + " is blank");
        }
    }

    private static Set<String> relativeSbtPaths(Path dir) throws IOException {
        Set<String> out = new TreeSet<>();
        for (Path file : filesWithExtension(dir, ".sbt")) {
            out.add(dir.relativize(file).toString().replace('\\', '/'));
        }
        return out;
    }

    private static List<Path> filesWithExtension(Path dir, String extension) throws IOException {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            return walk.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(extension))
                    .sorted()
                    .toList();
        }
    }

    private static void collectVanillaKeys(JsonElement element, Set<String> out) {
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            String value = element.getAsString();
            if (value.startsWith("vanilla.") && !value.contains(" ")) {
                out.add(value);
            }
        } else if (element.isJsonArray()) {
            element.getAsJsonArray().forEach(child -> collectVanillaKeys(child, out));
        } else if (element.isJsonObject()) {
            element.getAsJsonObject().entrySet().forEach(entry -> collectVanillaKeys(entry.getValue(), out));
        }
    }

    private static List<String> langKeys(String language) throws IOException {
        List<String> keys = new ArrayList<>();
        try (JsonReader reader = new JsonReader(Files.newBufferedReader(ROOT.resolve("lang/" + language + ".json"), StandardCharsets.UTF_8))) {
            reader.beginObject();
            while (reader.hasNext()) {
                keys.add(reader.nextName());
                reader.skipValue();
            }
            reader.endObject();
        }
        return keys;
    }
}

