package dev.dzenthai.storybound.module.world;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.dzenthai.storybound.core.logic.Condition;
import dev.dzenthai.storybound.core.logic.LogicCodecs;
import dev.dzenthai.storybound.core.logic.StructureRef;
import dev.dzenthai.storybound.core.logic.WorldPlaces;
import dev.dzenthai.storybound.core.text.StoryText;
import dev.dzenthai.storybound.module.document.DocumentDefinition;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryCodecs;
import net.minecraft.nbt.CompoundTag;
import dev.dzenthai.storybound.platform.StackData;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import dev.dzenthai.storybound.platform.Codecs;
import net.minecraft.util.ExtraCodecs;

/**
 * {@code data/<ns>/storybound/world_rules/<path>.json}. Server-only world-level rules edited in Dev Mode's
 * World Setup tab: item locks, mob spawn locks, place locks (dimension/biome/structure), and general loot modifiers.
 */
public sealed interface WorldRuleDefinition permits WorldRuleDefinition.ItemLock, WorldRuleDefinition.MobLock,
        WorldRuleDefinition.PlaceLock, WorldRuleDefinition.LootModifierRule {

    Codec<WorldRuleDefinition> CODEC = Codecs.lazyInitialized(() -> Kind.CODEC.dispatch("type", WorldRuleDefinition::kind, kind -> kind.codec().codec()));

    Codec<List<ResourceLocation>> ID_LIST = Codecs.either(ResourceLocation.CODEC, ResourceLocation.CODEC.listOf())
            .xmap(either -> either.map(List::of, Function.identity()),
                    list -> list.size() == 1 ? Either.left(list.get(0)) : Either.right(list));

    Codec<List<StructureRef>> STRUCTURES = Codecs.either(StructureRef.CODEC, StructureRef.CODEC.listOf())
            .xmap(either -> either.map(List::of, Function.identity()),
                    list -> list.size() == 1 ? Either.left(list.get(0)) : Either.right(list));

    Codec<List<EntryRef>> ENTRY_REFS = Codecs.either(EntryRef.CODEC, EntryRef.CODEC.listOf())
            .xmap(either -> either.map(List::of, Function.identity()),
                    list -> list.size() == 1 ? Either.left(list.get(0)) : Either.right(list));

    Kind kind();

    Optional<String> title();

    boolean enabled();

    enum Kind implements StringRepresentable {
        ITEM("item", () -> ItemLock.CODEC),
        MOB("mob", () -> MobLock.CODEC),
        PLACE("place", () -> PlaceLock.CODEC),
        LOOT("loot", () -> LootModifierRule.CODEC);

        public static final Codec<Kind> CODEC = StringRepresentable.fromEnum(Kind::values);

        private final String name;
        private final Supplier<MapCodec<? extends WorldRuleDefinition>> codec;

        Kind(String name, Supplier<MapCodec<? extends WorldRuleDefinition>> codec) {
            this.name = name;
            this.codec = codec;
        }

        public MapCodec<? extends WorldRuleDefinition> codec() {
            return codec.get();
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    /**
     * A registry entry id ({@code minecraft:diamond_sword}) or tag ({@code #minecraft:swords}). Unlike
     * {@link RegistryCodecs#homogeneousList}, a list of {@code EntryRef} allows mixing tags and individual ids
     * in one rule and gracefully tolerates removed mod ids until the validator reports them.
     */
    record EntryRef(ResourceLocation id, boolean tag) {
        public static final Codec<EntryRef> CODEC = Codec.STRING.comapFlatMap(EntryRef::parse, EntryRef::toString);

        public static DataResult<EntryRef> parse(String raw) {
            boolean isTag = raw.startsWith("#");
            return ResourceLocation.read(isTag ? raw.substring(1) : raw).map(id -> new EntryRef(id, isTag));
        }

        public static EntryRef ofId(ResourceLocation id) {
            return new EntryRef(id, false);
        }

        public static EntryRef ofTag(ResourceLocation id) {
            return new EntryRef(id, true);
        }

        /** Resolves every matching item currently registered (empty when unknown). */
        public void resolveItems(Set<Item> out) {
            if (tag) {
                BuiltInRegistries.ITEM.getTag(TagKey.create(Registries.ITEM, id))
                        .ifPresent(holders -> holders.forEach(holder -> out.add(holder.value())));
            } else {
                BuiltInRegistries.ITEM.getOptional(id).ifPresent(out::add);
            }
        }

        /** Resolves every matching entity type currently registered (empty when unknown). */
        public void resolveEntities(Set<EntityType<?>> out) {
            if (tag) {
                BuiltInRegistries.ENTITY_TYPE.getTag(TagKey.create(Registries.ENTITY_TYPE, id))
                        .ifPresent(holders -> holders.forEach(holder -> out.add(holder.value())));
            } else {
                BuiltInRegistries.ENTITY_TYPE.getOptional(id).ifPresent(out::add);
            }
        }

        public boolean matchesItem(ItemStack stack) {
            if (stack.isEmpty()) {
                return false;
            }
            if (tag) {
                return stack.is(TagKey.create(Registries.ITEM, id));
            }
            return BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(id);
        }

        public boolean matchesEntity(EntityType<?> entityType) {
            if (tag) {
                return entityType.is(TagKey.create(Registries.ENTITY_TYPE, id));
            }
            return BuiltInRegistries.ENTITY_TYPE.getKey(entityType).equals(id);
        }

        public <T> boolean existsIn(Registry<T> registry, ResourceKey<Registry<T>> key) {
            return tag ? registry.getTag(TagKey.create(key, id)).isPresent() : registry.containsKey(id);
        }

        @Override
        public String toString() {
            return (tag ? "#" : "") + id;
        }
    }

    static Set<Item> resolveItems(List<EntryRef> refs) {
        Set<Item> items = new LinkedHashSet<>();
        for (EntryRef ref : refs) {
            ref.resolveItems(items);
        }
        return items;
    }

    static Set<EntityType<?>> resolveEntities(List<EntryRef> refs) {
        Set<EntityType<?>> entities = new LinkedHashSet<>();
        for (EntryRef ref : refs) {
            ref.resolveEntities(entities);
        }
        return entities;
    }

    /**
     * Locks one or more items (or item tags) until {@code unlock} conditions pass.
     */
    record ItemLock(Optional<String> title, boolean enabled, List<EntryRef> items, Optional<Condition> unlock,
                    boolean blockUse, boolean blockAttack, boolean blockEquip, boolean blockCraft,
                    boolean blockPickup, boolean hideInJei, Optional<StoryText> message) implements WorldRuleDefinition {

        public static final MapCodec<ItemLock> CODEC = ExtraCodecs.validate(RecordCodecBuilder.<ItemLock>mapCodec(instance -> instance.group(
                Codecs.optionalFieldOf(Codec.STRING, "title").forGetter(ItemLock::title),
                Codecs.optionalFieldOf(Codec.BOOL, "enabled", true).forGetter(ItemLock::enabled),
                ENTRY_REFS.fieldOf("items").forGetter(ItemLock::items),
                Codecs.optionalFieldOf(LogicCodecs.CONDITION, "unlock").forGetter(ItemLock::unlock),
                Codecs.optionalFieldOf(Codec.BOOL, "block_use", true).forGetter(ItemLock::blockUse),
                Codecs.optionalFieldOf(Codec.BOOL, "block_attack", true).forGetter(ItemLock::blockAttack),
                Codecs.optionalFieldOf(Codec.BOOL, "block_equip", true).forGetter(ItemLock::blockEquip),
                Codecs.optionalFieldOf(Codec.BOOL, "block_craft", false).forGetter(ItemLock::blockCraft),
                Codecs.optionalFieldOf(Codec.BOOL, "block_pickup", false).forGetter(ItemLock::blockPickup),
                Codecs.optionalFieldOf(Codec.BOOL, "hide_in_jei", false).forGetter(ItemLock::hideInJei),
                Codecs.optionalFieldOf(StoryText.CODEC, "message").forGetter(ItemLock::message)
        ).apply(instance, ItemLock::new)), lock -> lock.items().isEmpty()
                ? DataResult.error(() -> "Item lock needs at least one item or #tag in 'items'")
                : DataResult.success(lock));

        @Override
        public Kind kind() {
            return Kind.ITEM;
        }
    }

    /**
     * Blocks natural/chunk/structure/patrol/reinforcement spawns (and optionally spawners) of matching mobs unless a
     * nearby player satisfies {@code unlock}. When {@code despawnExisting} is true, already-spawned matching mobs are
     * also removed (skipping named, tamed, leashed, summoned, and Storybound NPC/boss entities). Optionally spawns
     * {@code replaceWith} instead.
     */
    record MobLock(Optional<String> title, boolean enabled, List<EntryRef> entities,
                   Optional<ResourceKey<Level>> dimension, Optional<HolderSet<Biome>> biome,
                   Optional<List<StructureRef>> structure, Optional<Condition> unlock,
                   boolean despawnExisting, boolean blockSpawners,
                   Optional<Holder<EntityType<?>>> replaceWith) implements WorldRuleDefinition {

        public static final MapCodec<MobLock> CODEC = ExtraCodecs.validate(RecordCodecBuilder.<MobLock>mapCodec(instance -> instance.group(
                Codecs.optionalFieldOf(Codec.STRING, "title").forGetter(MobLock::title),
                Codecs.optionalFieldOf(Codec.BOOL, "enabled", true).forGetter(MobLock::enabled),
                ENTRY_REFS.fieldOf("entities").forGetter(MobLock::entities),
                Codecs.optionalFieldOf(Level.RESOURCE_KEY_CODEC, "dimension").forGetter(MobLock::dimension),
                Codecs.optionalFieldOf(RegistryCodecs.homogeneousList(Registries.BIOME), "biome").forGetter(MobLock::biome),
                Codecs.optionalFieldOf(STRUCTURES, "structure").forGetter(MobLock::structure),
                Codecs.optionalFieldOf(LogicCodecs.CONDITION, "unlock").forGetter(MobLock::unlock),
                Codecs.optionalFieldOf(Codec.BOOL, "despawn_existing", true).forGetter(MobLock::despawnExisting),
                Codecs.optionalFieldOf(Codec.BOOL, "block_spawners", false).forGetter(MobLock::blockSpawners),
                Codecs.optionalFieldOf(BuiltInRegistries.ENTITY_TYPE.holderByNameCodec(), "replace_with").forGetter(MobLock::replaceWith)
        ).apply(instance, MobLock::new)), lock -> lock.entities().isEmpty()
                ? DataResult.error(() -> "Mob lock needs at least one entity or #tag in 'entities'")
                : DataResult.success(lock));

        @Override
        public Kind kind() {
            return Kind.MOB;
        }

        public WorldPlaces.Place place() {
            return new WorldPlaces.Place(dimension, biome, structure);
        }
    }

    /**
     * Locks entry into a dimension, biome, or structure until {@code unlock} passes.
     */
    record PlaceLock(Optional<String> title, boolean enabled, Optional<ResourceKey<Level>> dimension,
                     Optional<HolderSet<Biome>> biome, Optional<List<StructureRef>> structure,
                     Optional<Condition> unlock, PlaceMode mode, List<HazardEffect> effects,
                     float damage, Optional<StoryText> message) implements WorldRuleDefinition {

        public static final MapCodec<PlaceLock> CODEC = ExtraCodecs.validate(RecordCodecBuilder.<PlaceLock>mapCodec(instance -> instance.group(
                Codecs.optionalFieldOf(Codec.STRING, "title").forGetter(PlaceLock::title),
                Codecs.optionalFieldOf(Codec.BOOL, "enabled", true).forGetter(PlaceLock::enabled),
                Codecs.optionalFieldOf(Level.RESOURCE_KEY_CODEC, "dimension").forGetter(PlaceLock::dimension),
                Codecs.optionalFieldOf(RegistryCodecs.homogeneousList(Registries.BIOME), "biome").forGetter(PlaceLock::biome),
                Codecs.optionalFieldOf(STRUCTURES, "structure").forGetter(PlaceLock::structure),
                Codecs.optionalFieldOf(LogicCodecs.CONDITION, "unlock").forGetter(PlaceLock::unlock),
                Codecs.optionalFieldOf(PlaceMode.CODEC, "mode", PlaceMode.BARRIER).forGetter(PlaceLock::mode),
                Codecs.optionalFieldOf(HazardEffect.CODEC.listOf(), "effects", List.of()).forGetter(PlaceLock::effects),
                Codecs.optionalFieldOf(Codec.floatRange(0.0f, 20.0f), "damage", 0.0f).forGetter(PlaceLock::damage),
                Codecs.optionalFieldOf(StoryText.CODEC, "message").forGetter(PlaceLock::message)
        ).apply(instance, PlaceLock::new)), lock -> lock.place().isEmpty()
                ? DataResult.error(() -> "Place lock needs at least one of 'dimension', 'biome', or 'structure'")
                : DataResult.success(lock));

        @Override
        public Kind kind() {
            return Kind.PLACE;
        }

        public WorldPlaces.Place place() {
            return new WorldPlaces.Place(dimension, biome, structure);
        }

        /** Whether this lock restricts the entire dimension (no finer biome or structure filter). */
        public boolean isDimensionWide() {
            return dimension.isPresent() && biome.isEmpty() && structure.isEmpty();
        }
    }

    enum PlaceMode implements StringRepresentable {
        BARRIER("barrier"),
        HAZARD("hazard");

        public static final Codec<PlaceMode> CODEC = StringRepresentable.fromEnum(PlaceMode::values);

        private final String name;

        PlaceMode(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    record HazardEffect(Holder<MobEffect> effect, int amplifier, int durationSeconds) {
        public static final Codec<HazardEffect> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                BuiltInRegistries.MOB_EFFECT.holderByNameCodec().fieldOf("effect").forGetter(HazardEffect::effect),
                Codecs.optionalFieldOf(Codec.intRange(0, 10), "amplifier", 0).forGetter(HazardEffect::amplifier),
                Codecs.optionalFieldOf(Codec.intRange(1, 60), "duration", 4).forGetter(HazardEffect::durationSeconds)
        ).apply(instance, HazardEffect::new));

        public MobEffectInstance createInstance() {
            return new MobEffectInstance(effect.value(), durationSeconds * 20, amplifier, true, true);
        }
    }

    /**
     * General Global Loot Modifier rule for any item: add, replace, or remove across chests, loot tables, or mob drops.
     */
    record LootModifierRule(Optional<String> title, boolean enabled, LootOperation operation,
                            List<ResourceLocation> tables, List<EntryRef> entities,
                            Optional<ResourceKey<Level>> dimension, Optional<HolderSet<Biome>> biome,
                            Optional<List<StructureRef>> structure, Optional<Condition> conditions,
                            float chance, DocumentDefinition.LootRule.Once once,
                            List<EntryRef> target, Optional<Holder<Item>> item,
                            int minCount, int maxCount, CompoundTag components) implements WorldRuleDefinition {

        public static final MapCodec<LootModifierRule> CODEC = ExtraCodecs.validate(RecordCodecBuilder.<LootModifierRule>mapCodec(instance -> instance.group(
                Codecs.optionalFieldOf(Codec.STRING, "title").forGetter(LootModifierRule::title),
                Codecs.optionalFieldOf(Codec.BOOL, "enabled", true).forGetter(LootModifierRule::enabled),
                Codecs.optionalFieldOf(LootOperation.CODEC, "operation", LootOperation.ADD).forGetter(LootModifierRule::operation),
                Codecs.optionalFieldOf(ID_LIST, "tables", List.of()).forGetter(LootModifierRule::tables),
                Codecs.optionalFieldOf(ENTRY_REFS, "entities", List.of()).forGetter(LootModifierRule::entities),
                Codecs.optionalFieldOf(Level.RESOURCE_KEY_CODEC, "dimension").forGetter(LootModifierRule::dimension),
                Codecs.optionalFieldOf(RegistryCodecs.homogeneousList(Registries.BIOME), "biome").forGetter(LootModifierRule::biome),
                Codecs.optionalFieldOf(STRUCTURES, "structure").forGetter(LootModifierRule::structure),
                Codecs.optionalFieldOf(LogicCodecs.CONDITION, "conditions").forGetter(LootModifierRule::conditions),
                Codecs.optionalFieldOf(Codec.floatRange(0.0f, 1.0f), "chance", 1.0f).forGetter(LootModifierRule::chance),
                Codecs.optionalFieldOf(DocumentDefinition.LootRule.Once.CODEC, "once", DocumentDefinition.LootRule.Once.NONE).forGetter(LootModifierRule::once),
                Codecs.optionalFieldOf(ENTRY_REFS, "target", List.of()).forGetter(LootModifierRule::target),
                Codecs.optionalFieldOf(StackData.ITEM_NON_AIR, "item").forGetter(LootModifierRule::item),
                Codecs.optionalFieldOf(Codec.intRange(1, 64), "min_count", 1).forGetter(LootModifierRule::minCount),
                Codecs.optionalFieldOf(Codec.intRange(1, 64), "max_count", 1).forGetter(LootModifierRule::maxCount),
                Codecs.optionalFieldOf(StackData.TAG, "components", new CompoundTag()).forGetter(LootModifierRule::components)
        ).apply(instance, LootModifierRule::new)), LootModifierRule::validate);

        private static DataResult<LootModifierRule> validate(LootModifierRule rule) {
            if (rule.operation() == LootOperation.ADD && rule.item().isEmpty()) {
                return DataResult.error(() -> "Loot modifier with operation 'add' needs an 'item'");
            }
            if (rule.operation() == LootOperation.REPLACE) {
                if (rule.target().isEmpty()) {
                    return DataResult.error(() -> "Loot modifier with operation 'replace' needs 'target' items");
                }
                if (rule.item().isEmpty()) {
                    return DataResult.error(() -> "Loot modifier with operation 'replace' needs a replacement 'item'");
                }
            }
            if (rule.operation() == LootOperation.REMOVE && rule.target().isEmpty()) {
                return DataResult.error(() -> "Loot modifier with operation 'remove' needs 'target' items");
            }
            if (rule.maxCount() < rule.minCount()) {
                return DataResult.error(() -> "Loot modifier 'max_count' (" + rule.maxCount() + ") must be >= 'min_count' (" + rule.minCount() + ")");
            }
            return DataResult.success(rule);
        }

        @Override
        public Kind kind() {
            return Kind.LOOT;
        }

        public WorldPlaces.Place place() {
            return new WorldPlaces.Place(dimension, biome, structure);
        }

        public boolean matchesTarget(ItemStack stack) {
            for (EntryRef ref : target) {
                if (ref.matchesItem(stack)) {
                    return true;
                }
            }
            return false;
        }

        public boolean matchesEntity(EntityType<?> entityType) {
            for (EntryRef ref : entities) {
                if (ref.matchesEntity(entityType)) {
                    return true;
                }
            }
            return false;
        }

        public int rollCount(RandomSource random) {
            if (maxCount <= minCount) {
                return minCount;
            }
            return minCount + random.nextInt(maxCount - minCount + 1);
        }

        public ItemStack createStack(int count) {
            Holder<Item> holder = item.orElseThrow();
            int clamped = Math.max(1, Math.min(count, holder.value().getMaxStackSize()));
            return StackData.stack(holder, clamped, components);
        }
    }

    enum LootOperation implements StringRepresentable {
        ADD("add"),
        REPLACE("replace"),
        REMOVE("remove");

        public static final Codec<LootOperation> CODEC = StringRepresentable.fromEnum(LootOperation::values);

        private final String name;

        LootOperation(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }
}

