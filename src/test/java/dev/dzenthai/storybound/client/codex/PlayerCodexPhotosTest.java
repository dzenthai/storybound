package dev.dzenthai.storybound.client.codex;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Regression tests for Codex photo path sanitization and non-ASCII world isolation. */
class PlayerCodexPhotosTest {
    @Test
    void rejectsTraversalSegments() {
        assertNotEquals(".", PlayerCodexPhotos.sanitizeSegment("."));
        assertNotEquals("..", PlayerCodexPhotos.sanitizeSegment(".."));
        assertNotEquals("", PlayerCodexPhotos.sanitizeSegment("   "));
        assertEquals("vanilla", PlayerCodexPhotos.sanitizeSegment("vanilla"));
    }

    @Test
    void isolatesNonAsciiWorldNamesWithoutBreakingAsciiSaves() {
        assertEquals("my_world", PlayerCodexPhotos.sanitizeWorldSegment("my_world"));
        String first = PlayerCodexPhotos.sanitizeWorldSegment("Новый мир");
        String second = PlayerCodexPhotos.sanitizeWorldSegment("Другой мир");
        assertNotEquals(first, second, "distinct Cyrillic world folders must not collide");
        assertTrue(first.matches("[a-z0-9_.-]+"), "world segment must be filesystem-safe: " + first);
        assertTrue(second.matches("[a-z0-9_.-]+"), "world segment must be filesystem-safe: " + second);
    }
}
