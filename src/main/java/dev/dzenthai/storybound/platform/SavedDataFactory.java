package dev.dzenthai.storybound.platform;

import java.util.function.BiFunction;
import java.util.function.Supplier;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** How a piece of world data is made fresh and read back from its file, with the world's registries at hand. */
public record SavedDataFactory<T extends SavedData>(Supplier<T> create, BiFunction<CompoundTag, HolderLookup.Provider, T> load) {

    /** The level's data under {@code name}, read from disk or made fresh the first time. */
    public T get(ServerLevel level, String name) {
        return level.getDataStorage().computeIfAbsent(tag -> load.apply(tag, level.registryAccess()), create, name);
    }
}
