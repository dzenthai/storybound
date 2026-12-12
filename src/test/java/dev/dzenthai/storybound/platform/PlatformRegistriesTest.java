package dev.dzenthai.storybound.platform;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.google.gson.JsonPrimitive;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.RegistryCodecs;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** What a client reads before the server's tags have come (Forge 1.20.1 sends the mod's data first). */
class PlatformRegistriesTest {
    private static final Codec<HolderSet<EntityType<?>>> TYPES = RegistryCodecs.homogeneousList(Registries.ENTITY_TYPE);

    @BeforeAll
    static void bootstrap() {
        dev.dzenthai.storybound.TestBootstrap.ensure();
    }

    @Test
    void aTagNotYetKnownReadsAndIsFilledLater() {
        TagKey<EntityType<?>> tag = TagKey.create(Registries.ENTITY_TYPE, new ResourceLocation("storybound_test", "sent_before_tags"));
        RegistryAccess access = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        JsonPrimitive json = new JsonPrimitive("#" + tag.location());

        assertThrows(IllegalStateException.class, () -> TYPES.parse(RegistryOps.create(JsonOps.INSTANCE, access), json),
                "the game's own ops: a tag the registry does not have yet throws");

        HolderSet<EntityType<?>> read = TYPES.parse(PlatformRegistries.tagAddingOps(JsonOps.INSTANCE, access), json)
                .getOrThrow(false, Codecs.THROW);
        assertTrue(read instanceof HolderSet.Named<?> named && named.key().equals(tag));
        assertSame(read, BuiltInRegistries.ENTITY_TYPE.getTag(tag).orElseThrow(),
                "the registry keeps the set, so binding the server's tags fills the one the definition holds");
    }

    @Test
    void anEntityIdStillReads() {
        RegistryAccess access = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        HolderSet<EntityType<?>> read = TYPES.parse(PlatformRegistries.tagAddingOps(JsonOps.INSTANCE, access), new JsonPrimitive("minecraft:zombie"))
                .getOrThrow(false, Codecs.THROW);
        assertTrue(read.size() == 1 && read.get(0).value() == EntityType.ZOMBIE);
    }
}
