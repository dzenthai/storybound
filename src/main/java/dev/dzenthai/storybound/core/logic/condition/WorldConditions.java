package dev.dzenthai.storybound.core.logic.condition;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.dzenthai.storybound.core.StoryException;
import dev.dzenthai.storybound.core.logic.EntitySelector;
import dev.dzenthai.storybound.core.logic.action.SceneActions;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import dev.dzenthai.storybound.core.logic.Area;
import dev.dzenthai.storybound.core.logic.Condition;
import dev.dzenthai.storybound.core.logic.ConditionType;
import dev.dzenthai.storybound.core.logic.ItemMatcher;
import dev.dzenthai.storybound.core.logic.PoiLookup;
import dev.dzenthai.storybound.core.logic.StoryContext;
import dev.dzenthai.storybound.core.logic.StructureRef;
import dev.dzenthai.storybound.core.state.PartyData;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryCodecs;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import dev.dzenthai.storybound.platform.Codecs;
import net.minecraft.util.ExtraCodecs;

/** Checks against the player's inventory, position and party. */
public final class WorldConditions {
    private WorldConditions() {}

    /** Counts matching items across the whole inventory, armor and offhand included. */
    public static int countItems(Player player, ItemMatcher matcher) {
        Inventory inventory = player.getInventory();
        int count = 0;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            if (matcher.test(inventory.getItem(slot))) {
                count += inventory.getItem(slot).getCount();
            }
        }
        return count;
    }

    /** The pieces of armour the player wears that match: only the four armour slots, not what is carried. */
    public static int countWorn(Player player, ItemMatcher matcher) {
        int count = 0;
        for (net.minecraft.world.item.ItemStack worn : player.getInventory().armor) {
            if (matcher.test(worn)) {
                count += worn.getCount();
            }
        }
        return count;
    }

    /** Returns true as soon as at least {@code target} matching items are found, avoiding scanning the rest of the inventory. */
    public static boolean hasAtLeast(Player player, ItemMatcher matcher, int target, boolean worn) {
        int found = 0;
        if (worn) {
            for (ItemStack stack : player.getInventory().armor) {
                if (matcher.test(stack)) {
                    found += stack.getCount();
                    if (found >= target) {
                        return true;
                    }
                }
            }
            return false;
        }
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (matcher.test(stack)) {
                found += stack.getCount();
                if (found >= target) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * {@code { "type": "has_item", "item": "minecraft:emerald", "count": 5 }} or with {@code "tag"}: carried anywhere in
     * the inventory, armour slots too. With {@code "worn": true}, only what the player has on
     * ({@code { "type": "has_item", "tag": "minecraft:trimmable_armor", "worn": true }}).
     */
    public record HasItem(ItemMatcher matcher, int count, boolean worn) implements Condition {
        public static final MapCodec<HasItem> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                ItemMatcher.MAP_CODEC.forGetter(HasItem::matcher),
                Codecs.optionalFieldOf(Codec.intRange(1, Integer.MAX_VALUE), "count", 1).forGetter(HasItem::count),
                Codecs.optionalFieldOf(Codec.BOOL, "worn", false).forGetter(HasItem::worn)
        ).apply(instance, HasItem::new));

        private int found(StoryContext context) {
            return worn ? countWorn(context.player(), matcher) : countItems(context.player(), matcher);
        }

        @Override
        public ConditionType<?> type() {
            return BuiltinConditions.HAS_ITEM.get();
        }

        @Override
        public boolean test(StoryContext context) {
            return hasAtLeast(context.player(), matcher, count, worn);
        }

        @Override
        public String describe(StoryContext context) {
            return (worn ? "wears " : "has ") + found(context) + ", wanted " + count;
        }
    }

    /**
     * Every given part must match: {@code dimension}, {@code biome} (id, #tag or list), {@code area}, {@code structure}
     * (id or #tag: the player is within such a structure), {@code outdoors} (see {@link #outdoors(ServerPlayer)}), and
     * {@code poi} (within {@code poi_radius} blocks of any matching point of interest, 12 blocks by default).
     */
    public record Location(Optional<ResourceKey<Level>> dimension, Optional<HolderSet<Biome>> biome, Optional<Area> area,
                           Optional<StructureRef> structure, Optional<Boolean> outdoors,
                           Optional<HolderSet<PoiType>> poi, int poiRadius) implements Condition {
        public static final int DEFAULT_POI_RADIUS = 12;

        public Location(Optional<ResourceKey<Level>> dimension, Optional<HolderSet<Biome>> biome, Optional<Area> area,
                        Optional<StructureRef> structure, Optional<Boolean> outdoors) {
            this(dimension, biome, area, structure, outdoors, Optional.empty(), DEFAULT_POI_RADIUS);
        }

        public static final MapCodec<Location> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                Codecs.optionalFieldOf(Level.RESOURCE_KEY_CODEC, "dimension").forGetter(Location::dimension),
                Codecs.optionalFieldOf(RegistryCodecs.homogeneousList(Registries.BIOME), "biome").forGetter(Location::biome),
                Codecs.optionalFieldOf(Area.CODEC, "area").forGetter(Location::area),
                Codecs.optionalFieldOf(StructureRef.CODEC, "structure").forGetter(Location::structure),
                Codecs.optionalFieldOf(Codec.BOOL, "outdoors").forGetter(Location::outdoors),
                Codecs.optionalFieldOf(RegistryCodecs.homogeneousList(Registries.POINT_OF_INTEREST_TYPE), "poi").forGetter(Location::poi),
                Codecs.optionalFieldOf(Codec.intRange(1, PoiLookup.MAX_RANGE), "poi_radius", DEFAULT_POI_RADIUS).forGetter(Location::poiRadius)
        ).apply(instance, Location::new));

        /**
         * Nothing above the player but air and leaves: not in a cave, under a roof or the Nether's ceiling, and not in
         * water (the surface counts a fluid as solid, so a swimmer or a boat is not outdoors).
         */
        public static boolean outdoors(ServerPlayer player) {
            BlockPos feet = player.blockPosition();
            return feet.getY() >= player.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, feet.getX(), feet.getZ());
        }

        @Override
        public ConditionType<?> type() {
            return BuiltinConditions.LOCATION.get();
        }

        @Override
        public void collectReferences(dev.dzenthai.storybound.core.logic.References references) {
            // The Nether with plains would never hold: the validator says so.
            references.place(new dev.dzenthai.storybound.core.logic.WorldPlaces.Place(dimension, biome, structure.map(java.util.List::of)));
        }

        @Override
        public boolean test(StoryContext context) {
            ServerPlayer player = context.player();
            if (dimension.isPresent() && !dimension.get().equals(player.level().dimension())) {
                return false;
            }
            if (area.isPresent() && !area.get().contains(player)) {
                return false;
            }
            if (outdoors.isPresent() && outdoors.get() != outdoors(player)) {
                return false;
            }
            if (biome.isPresent() && !biome.get().contains(player.level().getBiome(player.blockPosition()))) {
                return false;
            }
            if (structure.isPresent() && !structure.get().contains(player.serverLevel(), player.blockPosition())) {
                return false;
            }
            if (poi.isPresent() && !PoiLookup.hasInRange(player, poi.get(), poiRadius)) {
                return false;
            }
            return true;
        }
    }

    /** True when the player is in a real party (not the implicit solo one) of at least {@code min_size} members. */
    public record InParty(int minSize) implements Condition {
        public static final MapCodec<InParty> CODEC = Codecs.optionalFieldOf(Codec.intRange(1, Integer.MAX_VALUE), "min_size", 1)
                .xmap(InParty::new, InParty::minSize);

        @Override
        public ConditionType<?> type() {
            return BuiltinConditions.IN_PARTY.get();
        }

        @Override
        public boolean test(StoryContext context) {
            return PartyData.get(context.server()).partyOf(context.player().getUUID())
                    .map(party -> party.members().size() >= minSize)
                    .orElse(false);
        }
    }

    public record Time(Optional<Period> period, Optional<Integer> min, Optional<Integer> max) implements Condition {
        public static final MapCodec<Time> CODEC = ExtraCodecs.validate(RecordCodecBuilder.<Time>mapCodec(instance -> instance.group(
                Codecs.optionalFieldOf(Period.CODEC, "period").forGetter(Time::period),
                Codecs.optionalFieldOf(Codec.intRange(0, 24000), "min").forGetter(Time::min),
                Codecs.optionalFieldOf(Codec.intRange(0, 24000), "max").forGetter(Time::max)
        ).apply(instance, Time::new)), time -> time.period().isEmpty() && time.min().isEmpty() && time.max().isEmpty()
                ? DataResult.error(() -> "Time condition requires 'period', 'min', or 'max'")
                : DataResult.success(time));

        @Override
        public ConditionType<?> type() {
            return BuiltinConditions.TIME.get();
        }

        @Override
        public boolean test(StoryContext context) {
            long tick = Math.floorMod(context.player().level().getDayTime(), 24000L);
            if (period.isPresent() && !period.get().contains(tick)) {
                return false;
            }
            if (min.isPresent() || max.isPresent()) {
                int from = min.orElse(0);
                int to = max.orElse(24000);
                return from <= to ? (tick >= from && tick <= to) : (tick >= from || tick <= to);
            }
            return true;
        }

        @Override
        public String describe(StoryContext context) {
            return "the time of day is " + Math.floorMod(context.player().level().getDayTime(), 24000L);
        }

        public enum Period implements StringRepresentable {
            DAY("day", 0, 12000),
            SUNSET("sunset", 12000, 13800),
            NIGHT("night", 13800, 22200),
            SUNRISE("sunrise", 22200, 24000);

            public static final Codec<Period> CODEC = StringRepresentable.fromEnum(Period::values);

            /** The period a tick of the day (0 to 23999) falls in. */
            public static Period of(long tick) {
                for (Period period : values()) {
                    if (period.contains(tick)) {
                        return period;
                    }
                }
                return DAY;
            }

            private final String name;
            private final int startTick;
            private final int endTick;

            Period(String name, int startTick, int endTick) {
                this.name = name;
                this.startTick = startTick;
                this.endTick = endTick;
            }

            public boolean contains(long tick) {
                return tick >= startTick && tick < endTick;
            }

            @Override
            public String getSerializedName() {
                return name;
            }
        }
    }

    public record Weather(State weather) implements Condition {
        public static final MapCodec<Weather> CODEC = State.CODEC.fieldOf("weather").xmap(Weather::new, Weather::weather);

        @Override
        public ConditionType<?> type() {
            return BuiltinConditions.WEATHER.get();
        }

        @Override
        public boolean test(StoryContext context) {
            Level level = context.player().level();
            return switch (weather) {
                case CLEAR -> !level.isRaining() && !level.isThundering();
                case RAIN -> level.isRaining();
                case THUNDER -> level.isThundering();
            };
        }

        @Override
        public String describe(StoryContext context) {
            Level level = context.player().level();
            return "the weather is " + (level.isThundering() ? "thunder" : level.isRaining() ? "rain" : "clear");
        }

        public enum State implements StringRepresentable {
            CLEAR("clear"),
            RAIN("rain"),
            THUNDER("thunder");

            public static final Codec<State> CODEC = StringRepresentable.fromEnum(State::values);

            private final String name;

            State(String name) {
                this.name = name;
            }

            @Override
            public String getSerializedName() {
                return name;
            }
        }
    }

    /**
     * {@code { "type": "entities", "entity": { "tag": "raider" }, "radius": 48, "max": 0 }}: how many living entities
     * that match {@code entity} (types, or a selector as an NPC binding's) are within {@code radius} blocks of a place,
     * taken as actions take one: the player by default, a {@code pos}, or an {@code offset} from {@code at}. Without
     * {@code min} or {@code max}, at least one; {@code max} 0, none left ("the raid is driven off"). Only entities in
     * loaded chunks count; dead and dying ones never.
     */
    public record Entities(EntitySelector entity, double radius, Optional<Integer> min, Optional<Integer> max, SceneActions.Place place)
            implements Condition {
        public static final MapCodec<Entities> CODEC = ExtraCodecs.validate(RecordCodecBuilder.<Entities>mapCodec(instance -> instance.group(
                EntitySelector.TYPES_OR_SELECTOR.fieldOf("entity").forGetter(Entities::entity),
                Codecs.optionalFieldOf(Codec.doubleRange(1, 128), "radius", 32.0).forGetter(Entities::radius),
                Codecs.optionalFieldOf(Codec.intRange(0, 10_000), "min").forGetter(Entities::min),
                Codecs.optionalFieldOf(Codec.intRange(0, 10_000), "max").forGetter(Entities::max),
                SceneActions.Place.MAP_CODEC.forGetter(Entities::place)
        ).apply(instance, Entities::new)), entities -> entities.min().isPresent() && entities.max().isPresent()
                && entities.min().get() > entities.max().get()
                ? DataResult.error(() -> "An entities condition's 'min' is above its 'max'")
                : DataResult.success(entities));

        @Override
        public ConditionType<?> type() {
            return BuiltinConditions.ENTITIES.get();
        }

        /** At least one when neither bound is written; none at least when only {@code max} is. */
        private int least() {
            return min.orElse(max.isPresent() ? 0 : 1);
        }

        @Override
        public boolean test(StoryContext context) {
            int minRequired = least();
            int maxAllowed = max.orElse(Integer.MAX_VALUE);
            int limit = max.isPresent() ? maxAllowed + 1 : minRequired;
            int found = countUpTo(context, limit);
            return found >= 0 && found >= minRequired && found <= maxAllowed;
        }

        /** Counts matching entities around the place, stopping early once {@code limit} matches are found. */
        private int countUpTo(StoryContext context, int limit) {
            SceneActions.Place.Resolved where;
            try {
                where = place.resolve(context);
            } catch (StoryException e) {
                return -1;
            }
            if (limit <= 0) {
                return 0;
            }
            Vec3 centre = where.pos();
            double reach = radius * radius;
            List<LivingEntity> matched = new ArrayList<>(Math.min(limit, 16));
            where.level().getEntities(EntityTypeTest.forClass(LivingEntity.class),
                    new AABB(centre, centre).inflate(radius),
                    found -> found.isAlive() && !found.isSpectator() && found.distanceToSqr(centre) <= reach && entity.matches(found),
                    matched, limit);
            return matched.size();
        }

        /** The entities that match around the place; -1 when the place cannot be found (no entity of the moment). */
        private int count(StoryContext context) {
            SceneActions.Place.Resolved where;
            try {
                where = place.resolve(context);
            } catch (StoryException e) {
                return -1;
            }
            Vec3 centre = where.pos();
            double reach = radius * radius;
            return where.level().getEntitiesOfClass(LivingEntity.class, new AABB(centre, centre).inflate(radius),
                    found -> found.isAlive() && !found.isSpectator() && found.distanceToSqr(centre) <= reach && entity.matches(found)).size();
        }

        @Override
        public String describe(StoryContext context) {
            int count = count(context);
            if (count < 0) {
                return "the place to count around could not be found";
            }
            String wanted = max.map(most -> least() + ".." + most).orElse("at least " + least());
            return count + " match within " + (int) radius + " blocks, wanted " + wanted;
        }
    }
}
