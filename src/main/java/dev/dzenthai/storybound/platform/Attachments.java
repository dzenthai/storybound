package dev.dzenthai.storybound.platform;

import com.mojang.serialization.Codec;
import dev.dzenthai.storybound.Storybound;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ICapabilitySerializable;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.event.AttachCapabilitiesEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

/**
 * The mod's data on entities, by {@link AttachmentType}: held in a field of every entity ({@link AttachmentCarrier}),
 * so it can still be read once the entity is removed (a villager turned into a zombie villager, a player who died),
 * and saved with the entity through a capability. A player who dies keeps the types marked {@code copyOnDeath}; one
 * coming back from the End keeps everything.
 */
public final class Attachments {
    static final Map<ResourceLocation, Supplier<? extends AttachmentType<?>>> TYPES = new ConcurrentHashMap<>();
    private static final ResourceLocation KEY = Storybound.id("attachments");

    private Attachments() {}

    public static void register(IEventBus modBus) {
        MinecraftForge.EVENT_BUS.addGenericListener(Entity.class, Attachments::attach);
        MinecraftForge.EVENT_BUS.addListener(Attachments::onClone);
    }

    /** The entity's data, created from the type's default (and kept) when it has none yet. */
    public static <T> T getData(Entity entity, Supplier<AttachmentType<T>> type) {
        Holder holder = holder(entity);
        AttachmentType<T> resolved = type.get();
        if (holder == null) {
            return resolved.createDefault();
        }
        return holder.get(resolved);
    }

    public static <T> boolean hasData(Entity entity, Supplier<AttachmentType<T>> type) {
        Holder holder = holder(entity);
        return holder != null && holder.values.containsKey(type.get());
    }

    public static <T> @Nullable T setData(Entity entity, Supplier<AttachmentType<T>> type, T value) {
        Holder holder = holder(entity);
        if (holder == null) {
            return null;
        }
        return holder.set(type.get(), value);
    }

    public static <T> @Nullable T removeData(Entity entity, Supplier<AttachmentType<T>> type) {
        Holder holder = holder(entity);
        if (holder == null) {
            return null;
        }
        return holder.remove(type.get());
    }

    private static @Nullable Holder holder(Entity entity) {
        return ((AttachmentCarrier) entity).storybound$attachments();
    }

    private static void attach(AttachCapabilitiesEvent<Entity> event) {
        Holder holder = new Holder(event.getObject());
        ((AttachmentCarrier) event.getObject()).storybound$setAttachments(holder);
        // Only for saving and loading with the entity: the data is read from the entity's field.
        event.addCapability(KEY, new ICapabilitySerializable<CompoundTag>() {
            @Override
            public <C> LazyOptional<C> getCapability(Capability<C> capability, @Nullable Direction side) {
                return LazyOptional.empty();
            }

            @Override
            public CompoundTag serializeNBT() {
                return holder.save();
            }

            @Override
            public void deserializeNBT(CompoundTag tag) {
                holder.load(tag);
            }
        });
    }

    private static void onClone(PlayerEvent.Clone event) {
        Holder from = holder(event.getOriginal());
        Holder to = holder(event.getEntity());
        if (from != null && to != null) {
            from.values.forEach((type, value) -> {
                if (!event.isWasDeath() || type.copyOnDeath()) {
                    to.values.put(type, value);
                }
            });
        }
    }

    public static final class Holder {
        private final Entity entity;
        private final Map<AttachmentType<?>, Object> values = new HashMap<>();

        Holder(Entity entity) {
            this.entity = entity;
        }

        @SuppressWarnings("unchecked")
        <T> T get(AttachmentType<T> type) {
            return (T) values.computeIfAbsent(type, absent -> type.createDefault());
        }

        @SuppressWarnings("unchecked")
        <T> @Nullable T set(AttachmentType<T> type, T value) {
            return (T) values.put(type, value);
        }

        @SuppressWarnings("unchecked")
        <T> @Nullable T remove(AttachmentType<T> type) {
            return (T) values.remove(type);
        }

        CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            if (values.isEmpty()) {
                // Most entities: an arrow or an item on the ground has nothing of the mod's.
                return tag;
            }
            RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, entity.level().registryAccess());
            values.forEach((type, value) -> {
                Tag saved = encode(type, value, ops);
                if (saved != null) {
                    tag.put(type.id().toString(), saved);
                }
            });
            return tag;
        }

        void load(CompoundTag tag) {
            if (tag.isEmpty()) {
                return;
            }
            RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, entity.level().registryAccess());
            for (String key : tag.getAllKeys()) {
                ResourceLocation id = ResourceLocation.tryParse(key);
                Supplier<? extends AttachmentType<?>> type = id != null ? TYPES.get(id) : null;
                if (type == null) {
                    Storybound.LOGGER.warn("Storybound: dropped unknown entity data {}", key);
                    continue;
                }
                decodeInto(type.get(), tag.get(key), ops);
            }
        }

        @SuppressWarnings("unchecked")
        private static <T> @Nullable Tag encode(AttachmentType<T> type, Object value, RegistryOps<Tag> ops) {
            Codec<T> codec = type.codec();
            if (codec == null) {
                return null;
            }
            return codec.encodeStart(ops, (T) value)
                    .resultOrPartial(error -> Storybound.LOGGER.error("Storybound: could not save {}: {}", type.id(), error))
                    .orElse(null);
        }

        private <T> void decodeInto(AttachmentType<T> type, Tag tag, RegistryOps<Tag> ops) {
            Codec<T> codec = type.codec();
            if (codec == null) {
                return;
            }
            codec.parse(ops, tag)
                    .resultOrPartial(error -> Storybound.LOGGER.error("Storybound: could not load {}: {}", type.id(), error))
                    .ifPresent(value -> values.put(type, value));
        }
    }
}
