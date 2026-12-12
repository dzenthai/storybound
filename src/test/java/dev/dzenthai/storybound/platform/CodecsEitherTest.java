package dev.dzenthai.storybound.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Two forms of one value, read as Minecraft 1.21's codec library reads them. */
class CodecsEitherTest {
    private record Point(int x, int y) {
        static final Codec<Point> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.INT.fieldOf("x").forGetter(Point::x),
                Codec.INT.fieldOf("y").forGetter(Point::y)
        ).apply(instance, Point::new));
    }

    /** A point, or a list of them: the shape of a condition or a list of conditions. */
    private static final Codec<Either<Point, List<Point>>> ONE_OR_MANY = Codecs.either(Point.CODEC, Point.CODEC.listOf());

    @BeforeAll
    static void bootstrap() {
        dev.dzenthai.storybound.TestBootstrap.ensure();
    }

    private static JsonElement json(String text) {
        return JsonParser.parseString(text);
    }

    @Test
    void eachFormReads() {
        assertEquals(Either.left(new Point(1, 2)), ONE_OR_MANY.parse(JsonOps.INSTANCE, json("{\"x\":1,\"y\":2}")).result().orElseThrow());
        assertEquals(Either.right(List.of(new Point(1, 2))), ONE_OR_MANY.parse(JsonOps.INSTANCE, json("[{\"x\":1,\"y\":2}]")).result().orElseThrow());
    }

    @Test
    void aTypoInTheFirstFormNamesItsError() {
        DataResult<Either<Point, List<Point>>> read = ONE_OR_MANY.parse(JsonOps.INSTANCE, json("{\"x\":1,\"why\":2}"));
        String message = read.error().orElseThrow().message();
        assertTrue(message.startsWith("Failed to parse either. First: "), message);
        assertTrue(message.contains("No key y"), "the first form's own error, not only \"Not a list\": " + message);
    }

    @Test
    void writtenInTheFormItWasRead() {
        assertEquals(json("{\"x\":1,\"y\":2}"), ONE_OR_MANY.encodeStart(JsonOps.INSTANCE, Either.left(new Point(1, 2))).result().orElseThrow());
        assertEquals(json("[{\"x\":1,\"y\":2}]"), ONE_OR_MANY.encodeStart(JsonOps.INSTANCE, Either.right(List.of(new Point(1, 2)))).result().orElseThrow());
    }

    @Test
    void aStacksCountOutOfRangeReadsAsOne() {
        ItemStack stack = StackData.CODEC.parse(JsonOps.INSTANCE, json("{\"id\":\"minecraft:emerald\",\"count\":128}")).result().orElseThrow();
        assertEquals(Items.EMERALD, stack.getItem());
        assertEquals(1, stack.getCount(), "as 1.21's ItemStack.CODEC: a count outside 1-99 is 1");
        assertEquals(3, StackData.CODEC.parse(JsonOps.INSTANCE, json("{\"id\":\"minecraft:emerald\",\"count\":3}")).result().orElseThrow().getCount());
        assertEquals("minecraft:emerald", BuiltInRegistries.ITEM.getKey(StackData.SIMPLE_CODEC.parse(JsonOps.INSTANCE, json("\"minecraft:emerald\"")).result().orElseThrow().getItem()).toString());
    }
}
