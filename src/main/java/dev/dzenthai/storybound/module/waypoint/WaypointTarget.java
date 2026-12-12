package dev.dzenthai.storybound.module.waypoint;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.dzenthai.storybound.core.logic.EntitySelector;
import dev.dzenthai.storybound.core.logic.StructureRef;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryCodecs;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import dev.dzenthai.storybound.platform.Codecs;

/**
 * Where a waypoint points: {@code { "pos": [x, y, z], "dimension": "minecraft:overworld" }}, {@code { "entity": "<uuid>" }},
 * {@code { "structure": "#minecraft:village" }}, {@code { "nearest": "minecraft:zombie" }}, {@code { "npc": "mypack:elder" }} or
 * {@code { "boss": "mypack:wraith" }} or {@code { "poi": "minecraft:meeting" }}.
 */
public sealed interface WaypointTarget {
    Codec<WaypointTarget> CODEC = Codecs.either(Fixed.CODEC, Codecs.either(Follow.CODEC, Codecs.either(Structure.CODEC,
            Codecs.either(Npc.CODEC, Codecs.either(Boss.CODEC, Codecs.either(Nearest.CODEC, Poi.CODEC)))))).xmap(
            either -> either.map(fixed -> (WaypointTarget) fixed, rest -> rest.map(follow -> (WaypointTarget) follow,
                    more -> more.map(structure -> (WaypointTarget) structure, last -> last.map(npc -> (WaypointTarget) npc,
                            end -> end.map(boss -> (WaypointTarget) boss, lastTarget -> lastTarget.map(nearest -> (WaypointTarget) nearest, poi -> poi)))))),
            target -> {
                if (target instanceof Fixed fixed) {
                    return Either.left(fixed);
                }
                if (target instanceof Follow follow) {
                    return Either.right(Either.left(follow));
                }
                if (target instanceof Structure structure) {
                    return Either.right(Either.right(Either.left(structure)));
                }
                if (target instanceof Npc npc) {
                    return Either.right(Either.right(Either.right(Either.left(npc))));
                }
                if (target instanceof Boss boss) {
                    return Either.right(Either.right(Either.right(Either.right(Either.left(boss)))));
                }
                if (target instanceof Nearest nearest) {
                    return Either.right(Either.right(Either.right(Either.right(Either.right(Either.left(nearest))))));
                }
                return Either.right(Either.right(Either.right(Either.right(Either.right(Either.right((Poi) target))))));
            });

    /** The nearest matching point of interest within range of each player. */
    record Poi(HolderSet<PoiType> poi, int range) implements WaypointTarget {
        public static final int DEFAULT_RANGE = 64;
        public static final int MAX_RANGE = dev.dzenthai.storybound.core.logic.PoiLookup.MAX_RANGE;
        public static final Codec<Poi> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                RegistryCodecs.homogeneousList(Registries.POINT_OF_INTEREST_TYPE).fieldOf("poi").forGetter(Poi::poi),
                Codecs.optionalFieldOf(Codec.intRange(1, MAX_RANGE), "range", DEFAULT_RANGE).forGetter(Poi::range)
        ).apply(instance, Poi::new));
    }

    /**
     * Where the target is, as written, for the validator ({@link dev.dzenthai.storybound.core.logic.WorldPlaces}): a
     * structure in its dimension, the nearest mob's place; empty for the others.
     */
    static Optional<dev.dzenthai.storybound.core.logic.WorldPlaces.Place> place(WaypointTarget target) {
        if (target instanceof Structure structure) {
            return Optional.of(new dev.dzenthai.storybound.core.logic.WorldPlaces.Place(Optional.of(structure.dimension()),
                    Optional.empty(), Optional.of(java.util.List.of(structure.structure()))));
        }
        if (target instanceof Nearest nearest) {
            return Optional.of(nearest.entity().place());
        }
        return Optional.empty();
    }

    /** @param dimension defaults to the overworld */
    record Fixed(Vec3 pos, ResourceKey<Level> dimension) implements WaypointTarget {
        public static final Codec<Fixed> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Vec3.CODEC.fieldOf("pos").forGetter(Fixed::pos),
                Codecs.optionalFieldOf(Level.RESOURCE_KEY_CODEC, "dimension", Level.OVERWORLD).forGetter(Fixed::dimension)
        ).apply(instance, Fixed::new));
    }

    /** Follows an entity (an NPC) wherever it is loaded; while it is not, its last known position is used. */
    record Follow(UUID entity) implements WaypointTarget {
        public static final Codec<Follow> CODEC = UUIDUtil.STRING_CODEC.fieldOf("entity").codec().xmap(Follow::new, Follow::entity);
    }

    /**
     * The nearest structure of that kind, found by a background search (see {@link StructureLocator}).
     *
     * @param dimension    where to search; the overworld by default
     * @param searchRadius in chunks
     * @param origin       where to search from, once for everyone; without it, near each player, following them as they
     *                     travel (see {@link Waypoints})
     */
    record Structure(StructureRef structure, ResourceKey<Level> dimension, int searchRadius, Optional<BlockPos> origin) implements WaypointTarget {
        public static final Codec<Structure> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                StructureRef.CODEC.fieldOf("structure").forGetter(Structure::structure),
                Codecs.optionalFieldOf(Level.RESOURCE_KEY_CODEC, "dimension", Level.OVERWORLD).forGetter(Structure::dimension),
                Codecs.optionalFieldOf(Codec.intRange(1, 512), "search_radius", StructureRef.DEFAULT_SEARCH_RADIUS).forGetter(Structure::searchRadius),
                Codecs.optionalFieldOf(BlockPos.CODEC, "origin").forGetter(Structure::origin)
        ).apply(instance, Structure::new));

        StructureLocator.Search searchFrom(BlockPos from) {
            return new StructureLocator.Search(structure, dimension, from, searchRadius);
        }
    }

    /**
     * An NPC, by its binding: {@code { "npc": "mypack:elder" }}. One picked by the mod (a {@code "one"} binding) is
     * followed as {@link Follow}: its last known place while it is not loaded; nothing while its part is empty (nobody
     * picked yet) or has ended. Any other NPC: the nearest entity it is, within {@code range} blocks of each player, as
     * {@link Nearest}. Without it, a quest could not point at an Elder the mod picked, whose uuid nobody knows
     * beforehand.
     */
    record Npc(ResourceLocation npc, int range) implements WaypointTarget {
        public static final Codec<Npc> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("npc").forGetter(Npc::npc),
                Codecs.optionalFieldOf(Codec.intRange(1, 256), "range", Nearest.DEFAULT_RANGE).forGetter(Npc::range)
        ).apply(instance, Npc::new));
    }

    /**
     * A boss, by its definition: {@code { "boss": "mypack:wraith" }}. The nearest living entity that is this boss (the
     * boss's own {@code entity} selector, so the waypoint never repeats it), within {@code range} blocks of each player,
     * as {@link Nearest}: kept once picked, the area where it was last seen once out of sight, nothing while none has
     * been seen.
     */
    record Boss(ResourceLocation boss, int range) implements WaypointTarget {
        public static final Codec<Boss> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("boss").forGetter(Boss::boss),
                Codecs.optionalFieldOf(Codec.intRange(1, 256), "range", Nearest.DEFAULT_RANGE).forGetter(Boss::range)
        ).apply(instance, Boss::new));
    }

    /**
     * The nearest living entity that matches, within {@code range} blocks of each player who sees the waypoint:
     * {@code { "nearest": "minecraft:zombie" }} (an id, a #tag or a list) or a selector,
     * {@code { "nearest": { "type": "minecraft:wolf", "tag": "alpha" }, "range": 128 }}. Only loaded entities count,
     * players never; nothing shows while none is near. See {@link Waypoints} for how a pick is kept.
     */
    record Nearest(EntitySelector entity, int range) implements WaypointTarget {
        public static final int DEFAULT_RANGE = 64;
        public static final Codec<Nearest> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                EntitySelector.TYPES_OR_SELECTOR.fieldOf("nearest").forGetter(Nearest::entity),
                Codecs.optionalFieldOf(Codec.intRange(1, 256), "range", DEFAULT_RANGE).forGetter(Nearest::range)
        ).apply(instance, Nearest::new));
    }
}
