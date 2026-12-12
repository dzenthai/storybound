package dev.dzenthai.storybound.platform;

import com.mojang.serialization.Codec;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * A kind of data an entity carries for the mod (a player's story state, an NPC's home): its default value, how it is
 * saved, and whether a player keeps it after dying. Read and written through {@link Attachments}.
 */
public final class AttachmentType<T> {
    private final Supplier<T> defaultValue;
    private final @Nullable Codec<T> codec;
    private final boolean copyOnDeath;
    private ResourceLocation id;

    private AttachmentType(Supplier<T> defaultValue, @Nullable Codec<T> codec, boolean copyOnDeath) {
        this.defaultValue = defaultValue;
        this.codec = codec;
        this.copyOnDeath = copyOnDeath;
    }

    public static <T> Builder<T> builder(Supplier<T> defaultValue) {
        return new Builder<>(defaultValue);
    }

    public ResourceLocation id() {
        return id;
    }

    T createDefault() {
        return defaultValue.get();
    }

    @Nullable Codec<T> codec() {
        return codec;
    }

    boolean copyOnDeath() {
        return copyOnDeath;
    }

    void setId(ResourceLocation id) {
        this.id = id;
    }

    public static final class Builder<T> {
        private final Supplier<T> defaultValue;
        private @Nullable Codec<T> codec;
        private boolean copyOnDeath;

        private Builder(Supplier<T> defaultValue) {
            this.defaultValue = defaultValue;
        }

        /** Saved with the entity; without a codec the data lives only while the entity is loaded. */
        public Builder<T> serialize(Codec<T> codec) {
            this.codec = codec;
            return this;
        }

        /** Kept by a player who dies and respawns. */
        public Builder<T> copyOnDeath() {
            this.copyOnDeath = true;
            return this;
        }

        public AttachmentType<T> build() {
            return new AttachmentType<>(defaultValue, codec, copyOnDeath);
        }
    }
}
