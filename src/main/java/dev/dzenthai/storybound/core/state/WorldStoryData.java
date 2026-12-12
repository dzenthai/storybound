package dev.dzenthai.storybound.core.state;

import com.mojang.serialization.DynamicOps;
import dev.dzenthai.storybound.Storybound;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import dev.dzenthai.storybound.platform.PlatformRegistries;
import dev.dzenthai.storybound.platform.SavedDataFactory;

/** The {@code world} scope: {@code data/storybound_world.dat} in the overworld. */
public final class WorldStoryData extends SavedData {
    private static final String NAME = "storybound_world";
    private static final SavedDataFactory<WorldStoryData> FACTORY = new SavedDataFactory<>(() -> new WorldStoryData(new StoryContainer()), WorldStoryData::load);

    private final StoryContainer container;

    private WorldStoryData(StoryContainer container) {
        this.container = container;
        container.setOnChange(this::setDirty);
    }

    public static WorldStoryData get(MinecraftServer server) {
        return FACTORY.get(server.overworld(), NAME);
    }

    public StoryContainer container() {
        return container;
    }

    private static WorldStoryData load(CompoundTag tag, HolderLookup.Provider registries) {
        DynamicOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, registries);
        StoryContainer container = StoryContainer.CODEC.parse(ops, tag.get("values"))
                .resultOrPartial(error -> Storybound.LOGGER.error("Storybound: failed to load world story state: {}", error))
                .orElseGet(StoryContainer::new);
        return new WorldStoryData(container);
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        HolderLookup.Provider registries = PlatformRegistries.access();
        StoryContainer.CODEC.encodeStart(RegistryOps.create(NbtOps.INSTANCE, registries), container)
                .resultOrPartial(error -> Storybound.LOGGER.error("Storybound: failed to save world story state: {}", error))
                .ifPresent(values -> tag.put("values", values));
        return tag;
    }
}
