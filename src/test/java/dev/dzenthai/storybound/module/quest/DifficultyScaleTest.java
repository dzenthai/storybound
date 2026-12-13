package dev.dzenthai.storybound.module.quest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class DifficultyScaleTest {
    @BeforeAll
    static void bootstrap() {
        dev.dzenthai.storybound.TestBootstrap.ensure();
    }

    private static QuestDefinition.Difficulty stars(int stars) {
        return new QuestDefinition.Difficulty(Optional.of(stars), Optional.empty());
    }

    private static QuestDefinition.Difficulty level(String id) {
        return new QuestDefinition.Difficulty(Optional.empty(), Optional.of(id));
    }

    private static DifficultyScale levels(int count) {
        return new DifficultyScale(DifficultyScale.Style.LEVELS, DifficultyScale.DEFAULT.levels().subList(0, count));
    }

    /** Five stars, five shades: each its own, as the Journal shows them (green, yellow, orange, red, burgundy). */
    @Test
    void eachStarHasItsOwnShade() {
        DifficultyScale scale = new DifficultyScale(DifficultyScale.Style.STARS, DifficultyScale.DEFAULT.levels());
        for (int stars = 1; stars <= DifficultyScale.MAX_STARS; stars++) {
            assertEquals(stars - 1, scale.shade(stars(stars), 5), stars + " stars");
        }
        assertEquals(2, scale.shade(level("hard"), 5), "a level on a star scale is its place: hard is 3 stars");
    }

    /** The default four levels spread over five shades: the easiest the first, the hardest the last, none shared. */
    @Test
    void levelsSpreadOverTheShades() {
        DifficultyScale scale = DifficultyScale.DEFAULT;
        assertEquals(List.of(0, 1, 3, 4), List.of(scale.shade(level("easy"), 5), scale.shade(level("normal"), 5),
                scale.shade(level("hard"), 5), scale.shade(level("deadly"), 5)), "green, yellow, red, burgundy");
        assertEquals(4, scale.shade(stars(5), 5), "more stars than levels show as the last level");
        assertEquals(List.of(0, 2, 4), List.of(levels(3).shade(level("easy"), 5), levels(3).shade(level("normal"), 5),
                levels(3).shade(level("hard"), 5)));
        assertEquals(List.of(0, 4), List.of(levels(2).shade(level("easy"), 5), levels(2).shade(level("normal"), 5)));
        assertEquals(0, levels(1).shade(level("easy"), 5), "a scale of one level: the first shade");
    }

    /** A level not on the scale has no shade: the Journal writes it in its plain ink. */
    @Test
    void aLevelNotOnTheScaleHasNoShade() {
        assertEquals(-1, DifficultyScale.DEFAULT.shade(level("impossible"), 5));
    }
}
