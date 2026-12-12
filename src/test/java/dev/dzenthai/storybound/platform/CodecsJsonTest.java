package dev.dzenthai.storybound.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** A story file's numbers and booleans, read as Minecraft 1.21 reads them. */
class CodecsJsonTest {
    @BeforeAll
    static void bootstrap() {
        dev.dzenthai.storybound.TestBootstrap.ensure();
    }

    @Test
    void theRightTypesRead() {
        assertEquals(5, Codec.INT.parse(Codecs.JSON, JsonParser.parseString("5")).result().orElseThrow());
        assertEquals(true, Codec.BOOL.parse(Codecs.JSON, JsonParser.parseString("true")).result().orElseThrow());
        assertEquals(0.5f, Codec.floatRange(0f, 1f).parse(Codecs.JSON, JsonParser.parseString("0.5")).result().orElseThrow());
    }

    @Test
    void aBooleanIsNotANumber() {
        assertEquals(1, Codec.INT.parse(JsonOps.INSTANCE, JsonParser.parseString("true")).result().orElseThrow(),
                "1.20.1's own JSON reads true as 1");
        assertTrue(Codec.INT.parse(Codecs.JSON, JsonParser.parseString("true")).error().orElseThrow().message().startsWith("Not a number"));
    }

    @Test
    void aNumberIsNotABoolean() {
        assertEquals(false, Codec.BOOL.parse(JsonOps.INSTANCE, JsonParser.parseString("256")).result().orElseThrow(),
                "1.20.1's own JSON reads a number as a boolean, by its lowest byte");
        assertTrue(Codec.BOOL.parse(Codecs.JSON, JsonParser.parseString("1")).error().orElseThrow().message().startsWith("Not a boolean"));
    }

    @Test
    void strictThroughRegistryOpsToo() {
        RegistryAccess access = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        assertTrue(Codec.BOOL.parse(RegistryOps.create(Codecs.JSON, access), JsonParser.parseString("0")).error().isPresent(),
                "story files are read through registry ops, which pass the reading on");
    }
}
