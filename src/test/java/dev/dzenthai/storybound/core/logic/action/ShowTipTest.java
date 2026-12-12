package dev.dzenthai.storybound.core.logic.action;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import dev.dzenthai.storybound.platform.Codecs;

class ShowTipTest {
    private static DataResult<WorldActions.ShowTip> parse(String json) {
        return WorldActions.ShowTip.CODEC.codec().parse(JsonOps.INSTANCE, JsonParser.parseString(json));
    }

    @Test
    void wordsAloneOrWithAKey() {
        assertEquals(Optional.empty(), parse("{ \"text\": \"mypack.tip.look\" }").getOrThrow(false, Codecs.THROW).keybind());
        assertEquals(Optional.of("key.sneak"),
                parse("{ \"text\": \"mypack.tip.sneak\", \"keybind\": \"key.sneak\" }").getOrThrow(false, Codecs.THROW).keybind());
    }

    @Test
    void aTipNeedsWords() {
        assertTrue(parse("{ \"keybind\": \"key.sneak\" }").error().isPresent());
    }
}
