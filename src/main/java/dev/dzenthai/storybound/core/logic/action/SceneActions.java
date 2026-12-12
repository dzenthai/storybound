package dev.dzenthai.storybound.core.logic.action;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.dzenthai.storybound.core.StoryException;
import dev.dzenthai.storybound.core.logic.Action;
import dev.dzenthai.storybound.core.logic.ActionType;
import dev.dzenthai.storybound.core.logic.References;
import dev.dzenthai.storybound.core.logic.StoryContext;
import dev.dzenthai.storybound.core.logic.EntitySelector;
import dev.dzenthai.storybound.core.logic.OnFail;
import dev.dzenthai.storybound.core.logic.PoiLookup;
import dev.dzenthai.storybound.core.logic.StoryTrace;
import dev.dzenthai.storybound.core.text.StoryText;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryCodecs;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.ForgeEventFactory;
import org.jetbrains.annotations.Nullable;
import dev.dzenthai.storybound.platform.Codecs;
import net.minecraft.util.ExtraCodecs;

/**
 * Actions that stage a scene without {@code run_command}, so the validator and the editor know what they do: an
 * entity appears (tagged, so a waypoint or an NPC binding can find it), someone is moved, an effect, a title on
 * screen, a sound at a place.
 */
public final class SceneActions {
    private SceneActions() {}

    /** Who an action is about: the player, or the context entity (the NPC talked to, the mob killed). */
    public enum Target implements StringRepresentable {
        PLAYER("player"),
        ENTITY("entity");

        public static final Codec<Target> CODEC = StringRepresentable.fromEnum(Target::values);

        private final String name;

        Target(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }

        Entity resolve(StoryContext context) throws StoryException {
            if (this == PLAYER) {
                return context.player();
            }
            if (context.entity() == null) {
                throw new StoryException(Component.literal("No entity here (an NPC, a killed mob or a dialogue partner) for \"entity\""));
            }
            return context.entity();
        }
    }

    /** Nearest matching point of interest within {@code radius} blocks of the player (default 64, max 128). */
    public record PoiAt(HolderSet<PoiType> poi, int radius) {
        public static final int DEFAULT_RADIUS = 64;
        public static final Codec<PoiAt> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                RegistryCodecs.homogeneousList(Registries.POINT_OF_INTEREST_TYPE).fieldOf("poi").forGetter(PoiAt::poi),
                Codecs.optionalFieldOf(Codec.intRange(1, PoiLookup.MAX_RANGE), "radius", DEFAULT_RADIUS).forGetter(PoiAt::radius)
        ).apply(instance, PoiAt::new));
    }

    /** What {@code at} points to: the player, the context entity, the nearest matching POI, or the nearest matching entity. */
    public sealed interface Anchor {
        Anchor PLAYER = new ByTarget(Target.PLAYER);
        Codec<Anchor> CODEC = Codecs.either(Target.CODEC, Codecs.either(PoiAt.CODEC, EntitySelector.CODEC)).xmap(
                either -> either.map(ByTarget::new, rest -> rest.map(ByPoi::new, ByEntity::new)),
                anchor -> {
                    if (anchor instanceof ByTarget target) {
                        return Either.left(target.target());
                    }
                    if (anchor instanceof ByPoi poi) {
                        return Either.right(Either.left(poi.poi()));
                    }
                    return Either.right(Either.right(((ByEntity) anchor).selector()));
                });

        record ByTarget(Target target) implements Anchor {}
        record ByPoi(PoiAt poi) implements Anchor {}
        record ByEntity(EntitySelector selector) implements Anchor {}
    }

    /**
     * Where: {@code pos} (with {@code dimension}, else the player's), or {@code offset} from {@code at}: the player by
     * default, the context entity, the nearest matching point of interest ({@code { "poi": "minecraft:meeting" }}), or
     * the nearest entity a selector matches within {@link RunScript#RANGE} blocks of the player
     * ({@code { "tag": "elder" }}: the village's Elder, wherever the story's trigger came from), in its dimension.
     * When {@code at} finds nothing near, {@code fallback} is tried if given; otherwise the action fails.
     */
    public record Place(Optional<Vec3> pos, Optional<ResourceKey<Level>> dimension, Anchor at, Optional<Anchor> fallback, Vec3 offset) {
        static final Place HERE = new Place(Optional.empty(), Optional.empty(), Anchor.PLAYER, Optional.empty(), Vec3.ZERO);
        public static final MapCodec<Place> MAP_CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                Codecs.optionalFieldOf(Vec3.CODEC, "pos").forGetter(Place::pos),
                Codecs.optionalFieldOf(Level.RESOURCE_KEY_CODEC, "dimension").forGetter(Place::dimension),
                Codecs.optionalFieldOf(Anchor.CODEC, "at", Anchor.PLAYER).forGetter(Place::at),
                Codecs.optionalFieldOf(Anchor.CODEC, "fallback").forGetter(Place::fallback),
                Codecs.optionalFieldOf(Vec3.CODEC, "offset", Vec3.ZERO).forGetter(Place::offset)
        ).apply(instance, Place::new));

        public record Resolved(ServerLevel level, Vec3 pos) {}

        public Resolved resolve(StoryContext context) throws StoryException {
            if (pos.isPresent()) {
                ServerLevel level = dimension.map(key -> context.server().getLevel(key)).orElse(context.level());
                if (level == null) {
                    throw new StoryException(Component.literal("Unknown dimension " + dimension.get().location()));
                }
                return new Resolved(level, pos.get().add(offset));
            }
            try {
                return resolveAnchor(context, at, offset);
            } catch (StoryException primary) {
                if (fallback.isPresent()) {
                    return resolveAnchor(context, fallback.get(), offset);
                }
                throw primary;
            }
        }

        static Resolved resolveAnchor(StoryContext context, Anchor anchor, Vec3 offset) throws StoryException {
            if (anchor instanceof Anchor.ByTarget byTarget) {
                Entity entity = byTarget.target().resolve(context);
                return new Resolved((ServerLevel) entity.level(), entity.position().add(offset));
            }
            if (anchor instanceof Anchor.ByPoi byPoi) {
                BlockPos found = PoiLookup.nearest(context.player(), byPoi.poi().poi(), byPoi.poi().radius()).orElse(null);
                if (found == null) {
                    throw new StoryException(Component.literal("No matching point of interest within " + byPoi.poi().radius() + " blocks"));
                }
                return new Resolved(context.player().serverLevel(), Vec3.atCenterOf(found).add(offset));
            }
            Entity entity = nearest(context, ((Anchor.ByEntity) anchor).selector());
            if (entity == null) {
                throw new StoryException(Component.literal("No entity matching the place's selector within " + (int) RunScript.RANGE + " blocks"));
            }
            return new Resolved((ServerLevel) entity.level(), entity.position().add(offset));
        }
    }

    /** The living entity a selector matches nearest the player, within {@link RunScript#RANGE} blocks; null when none. */
    public static @Nullable Entity nearest(StoryContext context, EntitySelector selector) {
        ServerPlayer player = context.player();
        Entity best = null;
        double bestDistance = RunScript.RANGE * RunScript.RANGE;
        for (Entity candidate : player.serverLevel().getEntities(player, player.getBoundingBox().inflate(RunScript.RANGE),
                candidate -> candidate.isAlive() && selector.matches(candidate))) {
            double distance = candidate.distanceToSqr(player);
            if (distance <= bestDistance) {
                best = candidate;
                bestDistance = distance;
            }
        }
        return best;
    }

    /**
     * {@code { "type": "spawn_entity", "entity": "minecraft:zombie", "pos": [10, 64, 20], "tag": "mypack_kairen" }}:
     * {@code count} entities (1 by default) at the place, with the tags (a waypoint at the nearest tagged entity or an
     * NPC binding can find them), a custom {@code name}, NBT as {@code /summon} takes it, and kept from despawning
     * unless {@code persistent} is false. With {@code leashed_to} (a selector), each is put on a lead held by the
     * nearest such entity within {@link #LEASH_RANGE} blocks of the place: a wandering trader's llamas, a farmer's cow.
     * One that cannot be leashed, or with no holder near, is spawned loose (the trace says why).
     */
    public record SpawnEntity(EntityType<?> entity, int count, Place place, List<String> tags, Optional<StoryText> name, Optional<CompoundTag> nbt,
                              boolean persistent, Optional<Boolean> unique, Optional<EntitySelector> leashedTo) implements Action {
        /** How far from the place a lead's holder is looked for: a lead breaks beyond 10 blocks. */
        static final double LEASH_RANGE = 8;
        /**
         * The tag every mob spawned by the story carries (its riders too): a world rule's mob lock neither stops its
         * spawn nor removes it, since the author asked for it.
         */
        public static final String STORY_SPAWN_TAG = "storybound:mob_lock_exempt";
        private static final Codec<List<String>> TAGS = Codecs.either(Codec.STRING, Codec.STRING.listOf())
                .xmap(either -> either.map(List::of, list -> list), list -> list.size() == 1 ? Either.left(list.get(0))
                        : Either.right(list));
        public static final MapCodec<SpawnEntity> CODEC = ExtraCodecs.validate(RecordCodecBuilder.<SpawnEntity>mapCodec(instance -> instance.group(
                BuiltInRegistries.ENTITY_TYPE.byNameCodec().fieldOf("entity").forGetter(SpawnEntity::entity),
                Codecs.optionalFieldOf(Codec.intRange(1, 64), "count", 1).forGetter(SpawnEntity::count),
                Place.MAP_CODEC.forGetter(SpawnEntity::place),
                Codecs.optionalFieldOf(TAGS, "tag", List.of()).forGetter(SpawnEntity::tags),
                Codecs.optionalFieldOf(StoryText.CODEC, "name").forGetter(SpawnEntity::name),
                Codecs.optionalFieldOf(CompoundTag.CODEC, "nbt").forGetter(SpawnEntity::nbt),
                Codecs.optionalFieldOf(Codec.BOOL, "persistent", true).forGetter(SpawnEntity::persistent),
                // Kept as written: an explicit false says "each player is meant to have their own" (see References#spawn).
                Codecs.optionalFieldOf(Codec.BOOL, "unique").forGetter(SpawnEntity::unique),
                Codecs.optionalFieldOf(EntitySelector.CODEC, "leashed_to").forGetter(SpawnEntity::leashedTo)
        ).apply(instance, SpawnEntity::new)), spawn -> spawn.isUnique() && spawn.tags().isEmpty()
                ? DataResult.error(() -> "'unique' needs a 'tag': it is how the entity already there is recognised")
                : DataResult.success(spawn));

        @Override
        public ActionType<?> type() {
            return BuiltinActions.SPAWN_ENTITY.get();
        }

        public boolean isUnique() {
            return unique.orElse(false);
        }

        @Override
        public void collectReferences(References references) {
            references.spawn(tags, unique);
        }

        @Override
        public void run(StoryContext context) throws StoryException {
            if (!entity.canSummon()) {
                throw new StoryException(Component.literal(BuiltInRegistries.ENTITY_TYPE.getKey(entity) + " cannot be spawned"));
            }
            Place.Resolved at = place.resolve(context);
            if (isUnique() && exists(at.level())) {
                // Not a failure: the actions after it (a sound, a line) still run.
                StoryTrace.note(context.player(), "spawn_entity", "skipped: a " + BuiltInRegistries.ENTITY_TYPE.getKey(entity) + " tagged " + tags + " is already there");
                return;
            }
            for (int i = 0; i < count; i++) {
                CompoundTag tag = nbt.map(CompoundTag::copy).orElseGet(CompoundTag::new);
                tag.putString("id", BuiltInRegistries.ENTITY_TYPE.getKey(entity).toString());
                Entity spawned = EntityType.loadEntityRecursive(tag, at.level(), created -> {
                    created.moveTo(at.pos().x, at.pos().y, at.pos().z, created.getYRot(), created.getXRot());
                    return created;
                });
                if (spawned == null) {
                    throw new StoryException(Component.literal("Could not spawn " + BuiltInRegistries.ENTITY_TYPE.getKey(entity)));
                }
                if (!freeSpot(at.level(), spawned)) {
                    StoryTrace.note(context.player(), "spawn_entity", BuiltInRegistries.ENTITY_TYPE.getKey(entity) + " spawned in blocks: no free spot within "
                            + FREE_UP + " blocks up or " + FREE_AROUND + " around " + BlockPos.containing(at.pos()).toShortString());
                }
                if (spawned instanceof Mob mob) {
                    // Before the spawn event, which a mob lock reads.
                    mob.addTag(STORY_SPAWN_TAG);
                    if (nbt.isEmpty()) {
                        // As /summon without NBT: equipment and variants the way the mob spawns naturally.
                        net.minecraftforge.event.ForgeEventFactory.onFinalizeSpawn(mob, at.level(), at.level().getCurrentDifficultyAt(BlockPos.containing(at.pos())), MobSpawnType.EVENT, null, null);
                    }
                    if (persistent) {
                        mob.setPersistenceRequired();
                    }
                }
                tags.forEach(spawned::addTag);
                // Riders too: a spider jockey's skeleton, passengers written in the NBT.
                spawned.getIndirectPassengers().forEach(rider -> {
                    if (rider instanceof Mob) {
                        rider.addTag(STORY_SPAWN_TAG);
                    }
                });
                name.ifPresent(text -> spawned.setCustomName(text.resolve(context.player()).toComponent()));
                if (!at.level().tryAddFreshEntityWithPassengers(spawned)) {
                    throw new StoryException(Component.literal("Could not spawn " + BuiltInRegistries.ENTITY_TYPE.getKey(entity) + ": the same uuid exists"));
                }
                leashedTo.ifPresent(selector -> leash(context, spawned, selector));
            }
        }

        private void leash(StoryContext context, Entity spawned, EntitySelector selector) {
            String what = BuiltInRegistries.ENTITY_TYPE.getKey(entity).toString();
            if (!(spawned instanceof Mob leashable) || !leashable.canBeLeashed(context.player())) {
                StoryTrace.note(context.player(), "spawn_entity", what + " cannot be put on a lead: spawned loose");
                return;
            }
            Entity holder = null;
            double best = LEASH_RANGE * LEASH_RANGE;
            for (Entity candidate : spawned.level().getEntities(spawned, spawned.getBoundingBox().inflate(LEASH_RANGE),
                    candidate -> candidate.isAlive() && selector.matches(candidate))) {
                double distance = candidate.distanceToSqr(spawned);
                if (distance <= best) {
                    holder = candidate;
                    best = distance;
                }
            }
            if (holder == null) {
                StoryTrace.note(context.player(), "spawn_entity", "no one to hold the lead within " + (int) LEASH_RANGE + " blocks: " + what + " spawned loose");
                return;
            }
            leashable.setLeashedTo(holder, true);
        }

        /** How far up, then around, a spawn stuck in blocks looks for room. */
        static final int FREE_UP = 8;
        static final int FREE_AROUND = 4;

        /**
         * Moves an entity stuck in blocks to the nearest place it fits: straight up (a hill where the offset was taken
         * from lower ground), then ring by ring around, at the same height and up. One that fits is left where it is,
         * also in the air or in water: a balcony or a pond may be meant. Returns false when nothing fits, leaving it
         * where it was.
         */
        static boolean freeSpot(ServerLevel level, Entity spawned) {
            if (level.noCollision(spawned)) {
                return true;
            }
            Vec3 origin = spawned.position();
            for (int up = 1; up <= FREE_UP; up++) {
                if (fitsAt(level, spawned, origin.add(0, up, 0))) {
                    return true;
                }
            }
            for (int ring = 1; ring <= FREE_AROUND; ring++) {
                for (int up = 0; up <= FREE_UP; up++) {
                    for (int dx = -ring; dx <= ring; dx++) {
                        for (int dz = -ring; dz <= ring; dz++) {
                            if ((Math.abs(dx) == ring || Math.abs(dz) == ring) && fitsAt(level, spawned, origin.add(dx, up, dz))) {
                                return true;
                            }
                        }
                    }
                }
            }
            spawned.moveTo(origin.x, origin.y, origin.z, spawned.getYRot(), spawned.getXRot());
            return false;
        }

        private static boolean fitsAt(ServerLevel level, Entity spawned, Vec3 pos) {
            if (pos.y < level.getMinBuildHeight() || pos.y > level.getMaxBuildHeight()) {
                return false;
            }
            spawned.moveTo(pos.x, pos.y, pos.z, spawned.getYRot(), spawned.getXRot());
            return level.noCollision(spawned);
        }

        /**
         * Whether an entity of this type with all these tags is in the level: loaded, or somewhere a module keeps it
         * meanwhile (an NPC waiting to respawn). One in an unloaded chunk is not seen.
         */
        private boolean exists(ServerLevel level) {
            if (!level.getEntities(entity, candidate -> candidate.isAlive() && candidate.getTags().containsAll(tags)).isEmpty()) {
                return true;
            }
            return ELSEWHERE.stream().anyMatch(check -> check.holds(level, entity, tags));
        }
    }

    /** Where an entity can be while it is not in the level, for {@code spawn_entity}'s {@code unique}. */
    @FunctionalInterface
    public interface Elsewhere {
        boolean holds(ServerLevel level, EntityType<?> type, List<String> tags);
    }

    private static final List<Elsewhere> ELSEWHERE = new java.util.concurrent.CopyOnWriteArrayList<>();

    /** Lets a module say an entity exists out of the level (core cannot depend on modules). */
    public static void registerElsewhere(Elsewhere check) {
        ELSEWHERE.add(check);
    }

    /** {@code { "type": "teleport", "pos": [10, 64, 20], "dimension": "minecraft:the_nether", "yaw": 90 }}: the player, or the context entity. */
    public record Teleport(Target target, Place place, Optional<Float> yaw, Optional<Float> pitch) implements Action {
        public static final MapCodec<Teleport> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                Codecs.optionalFieldOf(Target.CODEC, "target", Target.PLAYER).forGetter(Teleport::target),
                Place.MAP_CODEC.forGetter(Teleport::place),
                Codecs.optionalFieldOf(Codec.FLOAT, "yaw").forGetter(Teleport::yaw),
                Codecs.optionalFieldOf(Codec.FLOAT, "pitch").forGetter(Teleport::pitch)
        ).apply(instance, Teleport::new));

        @Override
        public ActionType<?> type() {
            return BuiltinActions.TELEPORT.get();
        }

        @Override
        public void run(StoryContext context) throws StoryException {
            Entity moved = target.resolve(context);
            Place.Resolved to = resolveDestination(context, moved);
            if (!moved.teleportTo(to.level(), to.pos().x, to.pos().y, to.pos().z, Set.of(), yaw.orElse(moved.getYRot()), pitch.orElse(moved.getXRot()))) {
                throw new StoryException(Component.literal("Could not teleport there"));
            }
        }

        private Place.Resolved resolveDestination(StoryContext context, Entity moved) throws StoryException {
            if (place.pos().isPresent()) {
                return place.resolve(context);
            }
            try {
                return resolveTeleportAnchor(context, moved, place.at(), place.offset());
            } catch (StoryException primary) {
                if (place.fallback().isPresent()) {
                    return resolveTeleportAnchor(context, moved, place.fallback().get(), place.offset());
                }
                throw primary;
            }
        }

        private static Place.Resolved resolveTeleportAnchor(StoryContext context, Entity moved, Anchor anchor, Vec3 offset) throws StoryException {
            if (anchor instanceof Anchor.ByPoi byPoi) {
                BlockPos found = PoiLookup.nearest(context.player(), byPoi.poi().poi(), byPoi.poi().radius()).orElse(null);
                if (found == null) {
                    throw new StoryException(Component.literal("No matching point of interest within " + byPoi.poi().radius() + " blocks"));
                }
                ServerLevel level = context.player().serverLevel();
                if (offset.equals(Vec3.ZERO)) {
                    for (int dx = -4; dx <= 4; dx += 8) {
                        for (int dz = -4; dz <= 4; dz += 8) {
                            level.getChunk(found.offset(dx, 0, dz));
                        }
                    }
                    Vec3 landing = PoiLookup.safeLanding(level, moved, found);
                    if (landing == null) {
                        throw new StoryException(Component.literal("No safe place to stand near the point of interest"));
                    }
                    return new Place.Resolved(level, landing);
                }
                return new Place.Resolved(level, Vec3.atBottomCenterOf(found).add(offset));
            }
            return Place.resolveAnchor(context, anchor, offset);
        }
    }

    /**
     * {@code { "type": "effect", "effect": "minecraft:blindness", "duration": 5 }}: gives the effect for {@code duration}
     * seconds (30 by default, -1 forever) at {@code amplifier} (0 is level I); {@code "clear": true} takes it away.
     */
    public record Effect(Holder<MobEffect> effect, Target target, int duration, int amplifier, boolean particles, boolean clear) implements Action {
        public static final MapCodec<Effect> CODEC = ExtraCodecs.validate(RecordCodecBuilder.<Effect>mapCodec(instance -> instance.group(
                BuiltInRegistries.MOB_EFFECT.holderByNameCodec().fieldOf("effect").forGetter(Effect::effect),
                Codecs.optionalFieldOf(Target.CODEC, "target", Target.PLAYER).forGetter(Effect::target),
                Codecs.optionalFieldOf(Codec.intRange(-1, 1_000_000), "duration", 30).forGetter(Effect::duration),
                Codecs.optionalFieldOf(Codec.intRange(0, 255), "amplifier", 0).forGetter(Effect::amplifier),
                Codecs.optionalFieldOf(Codec.BOOL, "particles", true).forGetter(Effect::particles),
                Codecs.optionalFieldOf(Codec.BOOL, "clear", false).forGetter(Effect::clear)
        ).apply(instance, Effect::new)), effect -> effect.duration() == 0
                ? DataResult.error(() -> "An effect needs a duration other than 0 (-1 is forever)")
                : DataResult.success(effect));

        @Override
        public ActionType<?> type() {
            return BuiltinActions.EFFECT.get();
        }

        @Override
        public void run(StoryContext context) throws StoryException {
            if (!(target.resolve(context) instanceof LivingEntity living)) {
                throw new StoryException(Component.literal("Effects need a living entity"));
            }
            if (clear) {
                living.removeEffect(effect.value());
                return;
            }
            int ticks = duration < 0 ? MobEffectInstance.INFINITE_DURATION : duration * 20;
            living.addEffect(new MobEffectInstance(effect.value(), ticks, amplifier, false, particles, true));
        }
    }

    /**
     * {@code { "type": "title", "title": "mypack.title.chapter_two", "subtitle": "mypack.title.the_ash" }}: a title, a
     * subtitle and the action bar line for the player; times in ticks.
     */
    public record Title(Optional<StoryText> title, Optional<StoryText> subtitle, Optional<StoryText> actionbar, int fadeIn, int stay, int fadeOut)
            implements Action {
        public static final MapCodec<Title> CODEC = ExtraCodecs.validate(RecordCodecBuilder.<Title>mapCodec(instance -> instance.group(
                Codecs.optionalFieldOf(StoryText.CODEC, "title").forGetter(Title::title),
                Codecs.optionalFieldOf(StoryText.CODEC, "subtitle").forGetter(Title::subtitle),
                Codecs.optionalFieldOf(StoryText.CODEC, "actionbar").forGetter(Title::actionbar),
                Codecs.optionalFieldOf(Codec.intRange(0, 600), "fade_in", 10).forGetter(Title::fadeIn),
                Codecs.optionalFieldOf(Codec.intRange(0, 2400), "stay", 70).forGetter(Title::stay),
                Codecs.optionalFieldOf(Codec.intRange(0, 600), "fade_out", 20).forGetter(Title::fadeOut)
        ).apply(instance, Title::new)), title -> title.title().isEmpty() && title.subtitle().isEmpty() && title.actionbar().isEmpty()
                ? DataResult.error(() -> "A title needs 'title', 'subtitle' or 'actionbar'")
                : DataResult.success(title));

        @Override
        public ActionType<?> type() {
            return BuiltinActions.TITLE.get();
        }

        @Override
        public void run(StoryContext context) {
            ServerPlayer player = context.player();
            player.connection.send(new ClientboundSetTitlesAnimationPacket(fadeIn, stay, fadeOut));
            // A subtitle shows only with a title; an empty title shows the subtitle alone. White unless the
            // story gives the words a colour of their own.
            if (title.isPresent() || subtitle.isPresent()) {
                subtitle.ifPresent(text -> player.connection.send(new ClientboundSetSubtitleTextPacket(
                        dev.dzenthai.storybound.core.text.ScreenTextColors.tinted(text.resolve(player).toComponent(),
                                dev.dzenthai.storybound.core.text.ScreenTextColors.TEXT))));
                player.connection.send(new ClientboundSetTitleTextPacket(title.map(text -> dev.dzenthai.storybound.core.text.ScreenTextColors
                        .tinted(text.resolve(player).toComponent(), dev.dzenthai.storybound.core.text.ScreenTextColors.HEADING))
                        .orElse(Component.empty())));
            }
            actionbar.ifPresent(text -> player.connection.send(new ClientboundSetActionBarTextPacket(text.resolve(player).toComponent())));
        }
    }

    /**
     * {@code { "type": "run_script", "script": "mypack:storm", "at": "entity" }}: runs a script of vanilla commands
     * (see {@link dev.dzenthai.storybound.core.data.VanillaScriptDefinition}) as the player, positioned at {@code at}:
     * the player (by default), the context entity ({@code entity}: the NPC talked to, the dialogue partner, the mob
     * killed; the player when there is none) or the nearest entity a selector matches within 64 blocks (nothing runs when
     * none is near). So {@code ~ ~ ~} in its lines is that place. A {@code wait} line hands the rest to a scheduled
     * {@code run_script} from the next line ({@code from}) at the place found at the start ({@code origin}), so it
     * survives a save. A command that fails to parse is skipped; the validator has said so already.
     */
    public record RunScript(ResourceLocation script, Optional<Anchor> at, Optional<Anchor> fallback, int from, Optional<Origin> origin)
            implements Action {
        public static final double RANGE = 64;
        public static final MapCodec<RunScript> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("script").forGetter(RunScript::script),
                Codecs.optionalFieldOf(Anchor.CODEC, "at").forGetter(RunScript::at),
                Codecs.optionalFieldOf(Anchor.CODEC, "fallback").forGetter(RunScript::fallback),
                Codecs.optionalFieldOf(Codec.intRange(0, 100_000), "from", 0).forGetter(RunScript::from),
                Codecs.optionalFieldOf(Origin.CODEC, "origin").forGetter(RunScript::origin)
        ).apply(instance, RunScript::new));

        /** Where the script runs: a place, its level and the way it faces (for {@code ^ ^ ^}). */
        public record Origin(Vec3 pos, ResourceKey<Level> dimension, float yaw, float pitch) {
            public static final Codec<Origin> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Vec3.CODEC.fieldOf("pos").forGetter(Origin::pos),
                    Level.RESOURCE_KEY_CODEC.fieldOf("dimension").forGetter(Origin::dimension),
                    Codecs.optionalFieldOf(Codec.FLOAT, "yaw", 0f).forGetter(Origin::yaw),
                    Codecs.optionalFieldOf(Codec.FLOAT, "pitch", 0f).forGetter(Origin::pitch)
            ).apply(instance, Origin::new));

            static Origin of(Entity entity) {
                return new Origin(entity.position(), entity.level().dimension(), entity.getYRot(), entity.getXRot());
            }
        }

        @Override
        public ActionType<?> type() {
            return BuiltinActions.RUN_SCRIPT.get();
        }

        @Override
        public void collectReferences(References references) {
            references.vanillaScript(script);
        }

        @Override
        public void run(StoryContext context) throws StoryException {
            var definition = dev.dzenthai.storybound.core.CoreDefinitions.VANILLA_SCRIPTS.serverStore().getOrNull(script);
            if (definition == null) {
                throw new StoryException(Component.literal("Unknown script " + script));
            }
            ServerPlayer player = context.player();
            Origin where = origin.orElse(null);
            if (where == null) {
                where = resolveOrigin(context);
                if (where == null) {
                    StoryTrace.note(player, "script " + script, "not run: no anchor matching 'at' near the player");
                    return;
                }
            }
            ServerLevel level = context.server().getLevel(where.dimension());
            if (level == null) {
                return;
            }
            net.minecraft.commands.CommandSourceStack source = player.createCommandSourceStack()
                    .withPosition(where.pos()).withRotation(new net.minecraft.world.phys.Vec2(where.pitch(), where.yaw())).withLevel(level)
                    .withPermission(dev.dzenthai.storybound.config.StoryboundConfig.COMMON.commandPermissionLevel.get())
                    .withSuppressedOutput();
            List<String> lines = definition.lines();
            for (int i = from; i < lines.size(); i++) {
                String line = lines.get(i);
                if (dev.dzenthai.storybound.core.data.VanillaScriptDefinition.skipped(line)) {
                    continue;
                }
                Double wait = dev.dzenthai.storybound.core.data.VanillaScriptDefinition.waitSeconds(line);
                if (wait != null) {
                    if (!wait.isNaN() && wait >= 0.05) {
                        double seconds = Math.min(wait, dev.dzenthai.storybound.core.data.VanillaScriptDefinition.MAX_WAIT);
                        new FlowActions.Schedule(seconds, List.of(new RunScript(script, at, fallback, i + 1, Optional.of(where))), OnFail.CONTINUE).run(context);
                        return;
                    }
                    continue;
                }
                context.server().getCommands().performPrefixedCommand(source, dev.dzenthai.storybound.core.data.VanillaScriptDefinition.command(line));
            }
        }

        private @Nullable Origin resolveOrigin(StoryContext context) {
            if (at.isEmpty()) {
                return Origin.of(context.player());
            }
            Origin resolved = resolveAnchorOrigin(context, at.get(), fallback.isEmpty());
            if (resolved == null && fallback.isPresent()) {
                resolved = resolveAnchorOrigin(context, fallback.get(), true);
            }
            return resolved;
        }

        private static @Nullable Origin resolveAnchorOrigin(StoryContext context, Anchor anchor, boolean allowPlayerForMissingEntity) {
            if (anchor instanceof Anchor.ByTarget byTarget) {
                if (byTarget.target() == Target.ENTITY) {
                    if (context.entity() != null) {
                        return Origin.of(context.entity());
                    }
                    return allowPlayerForMissingEntity ? Origin.of(context.player()) : null;
                }
                return Origin.of(context.player());
            }
            if (anchor instanceof Anchor.ByPoi byPoi) {
                return PoiLookup.nearest(context.player(), byPoi.poi().poi(), byPoi.poi().radius())
                        .map(pos -> new Origin(Vec3.atCenterOf(pos), context.player().serverLevel().dimension(), 0f, 0f))
                        .orElse(null);
            }
            Entity found = nearest(context, ((Anchor.ByEntity) anchor).selector());
            return found != null ? Origin.of(found) : null;
        }
    }

    /**
     * {@code { "type": "fade", "in": 0.5, "stay": 1, "out": 0.5, "color": "#000000" }}: the player's screen fades to the
     * colour and back (see {@link ScreenFade}): a time cut ("three hours later"), waking up, the start of a scene.
     */
    public record Fade(ScreenFade fade) implements Action {
        public static final MapCodec<Fade> CODEC = ScreenFade.MAP_CODEC.xmap(Fade::new, Fade::fade);

        @Override
        public ActionType<?> type() {
            return BuiltinActions.FADE.get();
        }

        @Override
        public void run(StoryContext context) {
            fade.send(context.player());
        }
    }

    /**
     * {@code { "type": "sound_at", "sound": "minecraft:entity.wither.spawn", "pos": [10, 64, 20] }}: a sound at a place,
     * heard by everyone near it (unlike {@code play_sound}, which only the player hears).
     */
    public record SoundAt(ResourceLocation sound, Place place, SoundSource source, float volume, float pitch) implements Action {
        public static final MapCodec<SoundAt> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("sound").forGetter(SoundAt::sound),
                Place.MAP_CODEC.forGetter(SoundAt::place),
                Codecs.optionalFieldOf(WorldActions.SOUND_SOURCE_CODEC, "source", SoundSource.MASTER).forGetter(SoundAt::source),
                Codecs.optionalFieldOf(Codec.floatRange(0, 10), "volume", 1f).forGetter(SoundAt::volume),
                Codecs.optionalFieldOf(Codec.floatRange(0.5f, 2f), "pitch", 1f).forGetter(SoundAt::pitch)
        ).apply(instance, SoundAt::new));

        @Override
        public ActionType<?> type() {
            return BuiltinActions.SOUND_AT.get();
        }

        @Override
        public void run(StoryContext context) throws StoryException {
            Place.Resolved at = place.resolve(context);
            at.level().playSound(null, at.pos().x, at.pos().y, at.pos().z, SoundEvent.createVariableRangeEvent(sound), source, volume, pitch);
        }
    }
}
