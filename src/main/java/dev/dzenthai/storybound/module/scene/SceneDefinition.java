package dev.dzenthai.storybound.module.scene;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.dzenthai.storybound.core.logic.Action;
import dev.dzenthai.storybound.core.logic.EntitySelector;
import dev.dzenthai.storybound.core.logic.LogicCodecs;
import dev.dzenthai.storybound.core.logic.StructureRef;
import dev.dzenthai.storybound.core.logic.action.ScreenFade;
import dev.dzenthai.storybound.core.text.StoryText;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryCodecs;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.phys.Vec3;
import dev.dzenthai.storybound.platform.Codecs;
import net.minecraft.util.ExtraCodecs;

/**
 * A scene ({@code scenes/<namespace>/<name>.json}): shots one after another, each a camera flight from one point to
 * another placed against an anchor (the player, an NPC, an entity a selector finds, a structure, a waypoint), and what
 * happens meanwhile at given seconds: a title as a quest's on screen, a line in subtitles with its voice-over, a sound,
 * a fade, actions. By default nothing hurts the watcher, mobs near leave them and the villagers alone and no monster
 * spawns there ({@code world: calm}), and pressing Space skips it unless {@code skippable} is {@code false}.
 * {@code on_end} runs when it is over.
 *
 * @param letterbox    black bars above and below while it plays
 * @param skippable    whether the watcher can skip the scene with Space (true by default)
 * @param invulnerable nothing hurts the watcher but the void and {@code /kill}
 * @param world        {@code calm}: mobs near do nothing to the watcher and villagers, no monster spawns near; {@code live}: the world goes on
 */
public record SceneDefinition(List<Shot> shots, boolean letterbox, boolean skippable, boolean invulnerable, World world, List<Action> onEnd,
                              Optional<ResourceLocation> music) {
    public static final Codec<SceneDefinition> CODEC = ExtraCodecs.validate(RecordCodecBuilder.<SceneDefinition>create(instance -> instance.group(
            Shot.CODEC.listOf().fieldOf("shots").forGetter(SceneDefinition::shots),
            Codecs.optionalFieldOf(Codec.BOOL, "letterbox", false).forGetter(SceneDefinition::letterbox),
            Codecs.optionalFieldOf(Codec.BOOL, "skippable", true).forGetter(SceneDefinition::skippable),
            Codecs.optionalFieldOf(Codec.BOOL, "invulnerable", true).forGetter(SceneDefinition::invulnerable),
            Codecs.optionalFieldOf(World.CODEC, "world", World.CALM).forGetter(SceneDefinition::world),
            Codecs.optionalFieldOf(LogicCodecs.ACTIONS, "on_end", List.of()).forGetter(SceneDefinition::onEnd),
            Codecs.optionalFieldOf(ResourceLocation.CODEC, "music").forGetter(SceneDefinition::music)
    ).apply(instance, SceneDefinition::new)), scene -> scene.shots().isEmpty()
            ? DataResult.error(() -> "A scene needs at least one shot")
            : DataResult.success(scene));

    public enum World implements StringRepresentable {
        CALM("calm"),
        LIVE("live");

        public static final Codec<World> CODEC = StringRepresentable.fromEnum(World::values);
        private final String name;

        World(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    /** How a flight speeds up and slows down. */
    public enum Ease implements StringRepresentable {
        LINEAR("linear"),
        IN("in"),
        OUT("out"),
        IN_OUT("in_out");

        public static final Codec<Ease> CODEC = StringRepresentable.fromEnum(Ease::values);
        private final String name;

        Ease(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }

        /** The share of the way gone at {@code t} of the time (both 0 to 1): smooth, no jump at either end. */
        public double apply(double t) {
            double x = Math.max(0, Math.min(1, t));
            return switch (this) {
                case LINEAR -> x;
                case IN -> x * x;
                case OUT -> 1 - (1 - x) * (1 - x);
                case IN_OUT -> x * x * (3 - 2 * x);
            };
        }
    }

    /** How a shot follows the one before it: a cut, a fade through black, or a glide from where the camera was. */
    public enum Transition implements StringRepresentable {
        CUT("cut"),
        FADE("fade"),
        EASE("ease");

        public static final Codec<Transition> CODEC = StringRepresentable.fromEnum(Transition::values);
        private final String name;

        Transition(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    /**
     * What points are placed against. {@code "player"}; {@code { "npc": "mypack:elder" }}; {@code { "entity": { "tag":
     * "x" } }} (the nearest such within 64 blocks); {@code { "structure": "#minecraft:village" }} (the one the player is
     * in, else the nearest one waypoints have found); {@code { "waypoint": "mypack:camp" }} (where the player sees it).
     */
    public sealed interface Anchor {
        Codec<Anchor> CODEC = Codecs.either(Codec.STRING.comapFlatMap(text -> text.equals("player")
                        ? DataResult.success(new PlayerAnchor()) : DataResult.error(() -> "An anchor is \"player\" or an object, got " + text), anchor -> "player"),
                ObjectAnchor.CODEC).xmap(either -> either.map(player -> (Anchor) player, object -> object.anchor()),
                anchor -> anchor instanceof PlayerAnchor player ? Either.left(player) : Either.right(ObjectAnchor.of(anchor)));
    }

    public record PlayerAnchor() implements Anchor {}

    public record NpcAnchor(ResourceLocation npc) implements Anchor {}

    public record EntityAnchor(EntitySelector entity) implements Anchor {}

    public record StructureAnchor(StructureRef structure) implements Anchor {}

    public record WaypointAnchor(ResourceLocation waypoint) implements Anchor {}

    public record PoiAnchor(HolderSet<PoiType> poi, int radius) implements Anchor {
        public static final int DEFAULT_RADIUS = 64;
    }

    /** The object form of an anchor: exactly one of its fields (optional {@code radius} with {@code poi}). */
    private record ObjectAnchor(Optional<ResourceLocation> npc, Optional<EntitySelector> entity, Optional<StructureRef> structure,
                                Optional<ResourceLocation> waypoint, Optional<HolderSet<PoiType>> poi, int radius) {
        static final Codec<ObjectAnchor> CODEC = ExtraCodecs.validate(RecordCodecBuilder.<ObjectAnchor>create(instance -> instance.group(
                Codecs.optionalFieldOf(ResourceLocation.CODEC, "npc").forGetter(ObjectAnchor::npc),
                Codecs.optionalFieldOf(EntitySelector.CODEC, "entity").forGetter(ObjectAnchor::entity),
                Codecs.optionalFieldOf(StructureRef.CODEC, "structure").forGetter(ObjectAnchor::structure),
                Codecs.optionalFieldOf(ResourceLocation.CODEC, "waypoint").forGetter(ObjectAnchor::waypoint),
                Codecs.optionalFieldOf(RegistryCodecs.homogeneousList(Registries.POINT_OF_INTEREST_TYPE), "poi").forGetter(ObjectAnchor::poi),
                Codecs.optionalFieldOf(Codec.intRange(4, 128), "radius", PoiAnchor.DEFAULT_RADIUS).forGetter(ObjectAnchor::radius)
        ).apply(instance, ObjectAnchor::new)), object -> (object.npc.isPresent() ? 1 : 0) + (object.entity.isPresent() ? 1 : 0)
                + (object.structure.isPresent() ? 1 : 0) + (object.waypoint.isPresent() ? 1 : 0) + (object.poi.isPresent() ? 1 : 0) == 1
                ? DataResult.success(object)
                : DataResult.error(() -> "An anchor names exactly one of npc, entity, structure, waypoint or poi"));

        Anchor anchor() {
            if (npc.isPresent()) {
                return new NpcAnchor(npc.get());
            }
            if (entity.isPresent()) {
                return new EntityAnchor(entity.get());
            }
            if (structure.isPresent()) {
                return new StructureAnchor(structure.get());
            }
            if (poi.isPresent()) {
                return new PoiAnchor(poi.get(), radius);
            }
            return new WaypointAnchor(waypoint.orElseThrow());
        }

        static ObjectAnchor of(Anchor anchor) {
            if (anchor instanceof NpcAnchor npc) {
                return new ObjectAnchor(Optional.of(npc.npc()), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), PoiAnchor.DEFAULT_RADIUS);
            }
            if (anchor instanceof EntityAnchor entity) {
                return new ObjectAnchor(Optional.empty(), Optional.of(entity.entity()), Optional.empty(), Optional.empty(), Optional.empty(), PoiAnchor.DEFAULT_RADIUS);
            }
            if (anchor instanceof StructureAnchor structure) {
                return new ObjectAnchor(Optional.empty(), Optional.empty(), Optional.of(structure.structure()), Optional.empty(), Optional.empty(), PoiAnchor.DEFAULT_RADIUS);
            }
            if (anchor instanceof WaypointAnchor waypoint) {
                return new ObjectAnchor(Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(waypoint.waypoint()), Optional.empty(), PoiAnchor.DEFAULT_RADIUS);
            }
            if (anchor instanceof PoiAnchor poi) {
                return new ObjectAnchor(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(poi.poi()), poi.radius());
            }
            throw new IllegalArgumentException("the player is written as a string");
        }
    }

    /**
     * Where the camera looks: {@code "anchor"} (the shot's anchor, followed when it is an entity), {@code "path"} (the
     * way it flies), {@code "free"} (6-DOF per-point yaw/pitch rotations relative to the anchor), or another anchor.
     */
    public sealed interface Look {
        Codec<Look> CODEC = Codecs.either(Codec.STRING.comapFlatMap(text -> switch (text) {
                    case "anchor" -> DataResult.success((Look) new AtAnchor());
                    case "path" -> DataResult.success((Look) new AlongPath());
                    case "player" -> DataResult.success((Look) new AtOther(new PlayerAnchor()));
                    case "free" -> DataResult.success((Look) new FreeLook());
                    default -> DataResult.error(() -> "look is \"anchor\", \"path\", \"player\", \"free\" or an anchor, got " + text);
                }, look -> look instanceof AlongPath ? "path"
                        : look instanceof FreeLook ? "free"
                        : look instanceof AtOther other && other.anchor() instanceof PlayerAnchor ? "player"
                        : "anchor"),
                ObjectAnchor.CODEC).xmap(either -> either.map(look -> look, object -> new AtOther(object.anchor())),
                look -> look instanceof AtOther other && !(other.anchor() instanceof PlayerAnchor) ? Either.right(ObjectAnchor.of(other.anchor())) : Either.left(look));
    }

    public record AtAnchor() implements Look {}

    public record AlongPath() implements Look {}

    public record FreeLook() implements Look {}

    public record AtOther(Anchor anchor) implements Look {}

    /** Camera orientation at one control point: yaw relative to the anchor's facing, and absolute pitch (-90 to 90). */
    public record Rotation(float yaw, float pitch) {
        public static final Codec<Rotation> CODEC = Codecs.listOf(Codec.FLOAT, 2, 2).comapFlatMap(list -> {
            float yaw = list.get(0);
            float pitch = list.get(1);
            if (!Float.isFinite(yaw) || !Float.isFinite(pitch) || pitch < -90f || pitch > 90f) {
                return DataResult.error(() -> "Camera rotation pitch must be between -90 and 90, got [" + yaw + ", " + pitch + "]");
            }
            return DataResult.success(new Rotation(yaw, pitch));
        }, rot -> List.of(rot.yaw(), rot.pitch()));
    }

    /**
     * The flight: {@code from}, optional intermediate spline points {@code via}, and {@code to} are offsets from the
     * anchor (right, up, forward, as the anchor faces; a structure or POI faces south), flown in {@code duration}
     * seconds or at {@code speed} blocks a second, one of them. Optional cinematic parameters control lens zoom
     * ({@code fov}/{@code fov_to}), rule-of-thirds composition ({@code look_offset}), horizon tilt ({@code roll}/{@code roll_to}),
     * handheld micro-drift ({@code shake}), minimum height above terrain/roofs ({@code above_ground}), automatic
     * collision/open-angle safety ({@code safe_angle}), and per-point {@code rotations} for {@code look: "free"}.
     */
    public record Camera(Vec3 from, List<Vec3> via, Vec3 to, Look look, Optional<Float> duration, Optional<Float> speed,
                         Ease ease, Optional<Float> fov, Optional<Float> fovTo, Vec3 lookOffset, float roll,
                         Optional<Float> rollTo, float shake, float aboveGround, boolean safeAngle, List<Rotation> rotations) {
        /** The longest shot: a scene is watched, not waited out. */
        public static final float MAX_SECONDS = 120;
        public static final int MAX_VIA = 16;
        public static final float MIN_FOV = 20;
        public static final float MAX_FOV = 120;
        public static final float MAX_ROLL = 30;
        public static final MapCodec<Camera> MAP_CODEC = ExtraCodecs.validate(RecordCodecBuilder.<Camera>mapCodec(instance -> instance.group(
                Vec3.CODEC.fieldOf("from").forGetter(Camera::from),
                Codecs.optionalFieldOf(Codecs.listOf(Vec3.CODEC, 0, MAX_VIA), "via", List.of()).forGetter(Camera::via),
                Codecs.optionalFieldOf(Vec3.CODEC, "to").forGetter(camera -> Optional.of(camera.to())),
                Codecs.optionalFieldOf(Look.CODEC, "look", new AtAnchor()).forGetter(Camera::look),
                Codecs.optionalFieldOf(Codec.floatRange(0.05f, MAX_SECONDS), "duration").forGetter(Camera::duration),
                Codecs.optionalFieldOf(Codec.floatRange(0.05f, 200f), "speed").forGetter(Camera::speed),
                Codecs.optionalFieldOf(Ease.CODEC, "ease", Ease.IN_OUT).forGetter(Camera::ease),
                Codecs.optionalFieldOf(Codec.floatRange(MIN_FOV, MAX_FOV), "fov").forGetter(Camera::fov),
                Codecs.optionalFieldOf(Codec.floatRange(MIN_FOV, MAX_FOV), "fov_to").forGetter(Camera::fovTo),
                Codecs.optionalFieldOf(Vec3.CODEC, "look_offset", Vec3.ZERO).forGetter(Camera::lookOffset),
                Codecs.optionalFieldOf(Codec.floatRange(-MAX_ROLL, MAX_ROLL), "roll", 0f).forGetter(Camera::roll),
                Codecs.optionalFieldOf(Codec.floatRange(-MAX_ROLL, MAX_ROLL), "roll_to").forGetter(Camera::rollTo),
                Codecs.optionalFieldOf(Codec.floatRange(0f, 1f), "shake", 0f).forGetter(Camera::shake),
                Codecs.optionalFieldOf(Codec.floatRange(0f, 64f), "above_ground", 0f).forGetter(Camera::aboveGround),
                Codecs.optionalFieldOf(Codec.BOOL, "safe_angle", true).forGetter(Camera::safeAngle),
                Codecs.optionalFieldOf(Codecs.listOf(Rotation.CODEC, 0, MAX_VIA + 2), "rotations", List.of()).forGetter(Camera::rotations)
        ).apply(instance, (from, via, to, look, duration, speed, ease, fov, fovTo, lookOffset, roll, rollTo, shake, aboveGround, safeAngle, rotations) ->
                new Camera(from, List.copyOf(via), to.orElse(from), look, duration, speed, ease, fov, fovTo, lookOffset, roll, rollTo, shake, aboveGround, safeAngle, List.copyOf(rotations)))), camera -> camera.duration().isPresent() == camera.speed().isPresent()
                        ? DataResult.error(() -> "A shot's camera has either 'duration' or 'speed'")
                        : DataResult.success(camera));
        public static final Codec<Camera> CODEC = MAP_CODEC.codec();

        /** How long the flight takes: as written, or by the curve's arc length at the speed; never longer than {@link #MAX_SECONDS}. */
        public float seconds() {
            float length = duration.orElseGet(() -> (float) (ScenePath.of(from, via, to).length() / speed.orElseThrow()));
            return Math.max(0.05f, Math.min(MAX_SECONDS, length));
        }
    }

    /**
     * One thing in a shot, at {@code at} seconds from its start (past the shot's end: at its end): a title, a caption,
     * a line, a sound, the music changed, a fade, a camera shake impulse, or actions.
     */
    public record Cue(float at, Optional<Title> title, Optional<Caption> caption, Optional<Line> line, Optional<Sound> sound,
                      Optional<ResourceLocation> music, Optional<ScreenFade> fade, Optional<Shake> shake, List<Action> actions) {
        public static final Codec<Cue> CODEC = ExtraCodecs.validate(RecordCodecBuilder.<Cue>create(instance -> instance.group(
                Codecs.optionalFieldOf(Codec.floatRange(0, Camera.MAX_SECONDS), "at", 0f).forGetter(Cue::at),
                Codecs.optionalFieldOf(Title.CODEC, "title").forGetter(Cue::title),
                Codecs.optionalFieldOf(Caption.CODEC, "caption").forGetter(Cue::caption),
                Codecs.optionalFieldOf(Line.CODEC, "line").forGetter(Cue::line),
                Codecs.optionalFieldOf(Sound.CODEC, "sound").forGetter(Cue::sound),
                Codecs.optionalFieldOf(ResourceLocation.CODEC, "music").forGetter(Cue::music),
                Codecs.optionalFieldOf(ScreenFade.CODEC, "fade").forGetter(Cue::fade),
                Codecs.optionalFieldOf(Shake.CODEC, "shake").forGetter(Cue::shake),
                Codecs.optionalFieldOf(LogicCodecs.ACTIONS, "actions", List.of()).forGetter(Cue::actions)
        ).apply(instance, Cue::new)), cue -> (cue.title.isPresent() ? 1 : 0) + (cue.caption.isPresent() ? 1 : 0) + (cue.line.isPresent() ? 1 : 0)
                + (cue.sound.isPresent() ? 1 : 0) + (cue.music.isPresent() ? 1 : 0) + (cue.fade.isPresent() ? 1 : 0)
                + (cue.shake.isPresent() ? 1 : 0) + (cue.actions.isEmpty() ? 0 : 1) == 1
                ? DataResult.success(cue)
                : DataResult.error(() -> "A cue in 'during' is exactly one of title, caption, line, sound, music, fade, shake or actions"));
    }

    /** A decaying camera-shake impulse (horn blast, heavy footstep, explosion). */
    public record Shake(float intensity, float duration) {
        public static final Codec<Shake> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.floatRange(0.01f, 2f).fieldOf("intensity").forGetter(Shake::intensity),
                Codecs.optionalFieldOf(Codec.floatRange(0.05f, 10f), "duration", 0.4f).forGetter(Shake::duration)
        ).apply(instance, Shake::new));
    }

    /** Where a caption stands on the screen. */
    public enum Position implements StringRepresentable {
        BOTTOM_LEFT("bottom_left"),
        TOP_LEFT("top_left"),
        CENTER("center");

        public static final Codec<Position> CODEC = StringRepresentable.fromEnum(Position::values);
        private final String name;

        Position(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    /**
     * A caption: a place and a time ("A village by the river. Three days later."), fading in and out at its
     * {@code position}; with {@code black}, on a black screen, as a silent film's title card. Shown for {@code duration}
     * seconds, else for as long as the words take to read.
     */
    public record Caption(StoryText text, Position position, boolean black, Optional<Float> duration) {
        public static final Codec<Caption> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                StoryText.CODEC.fieldOf("text").forGetter(Caption::text),
                Codecs.optionalFieldOf(Position.CODEC, "position", Position.BOTTOM_LEFT).forGetter(Caption::position),
                Codecs.optionalFieldOf(Codec.BOOL, "black", false).forGetter(Caption::black),
                Codecs.optionalFieldOf(Codec.floatRange(0.5f, Camera.MAX_SECONDS), "duration").forGetter(Caption::duration)
        ).apply(instance, Caption::new));
    }

    /** Big in the middle of the screen, as a quest's title when it starts. */
    public record Title(StoryText text, Optional<StoryText> subtitle) {
        public static final Codec<Title> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                StoryText.CODEC.fieldOf("text").forGetter(Title::text),
                Codecs.optionalFieldOf(StoryText.CODEC, "subtitle").forGetter(Title::subtitle)
        ).apply(instance, Title::new));
    }

    /**
     * A line in subtitles: who says it ({@code speaker}, a name), the words, its voice-over ({@code sound}); shown for
     * {@code duration} seconds, else for as long as the words take to read.
     */
    public record Line(Optional<StoryText> speaker, StoryText text, Optional<ResourceLocation> sound, Optional<Float> duration) {
        public static final Codec<Line> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codecs.optionalFieldOf(StoryText.CODEC, "speaker").forGetter(Line::speaker),
                StoryText.CODEC.fieldOf("text").forGetter(Line::text),
                Codecs.optionalFieldOf(ResourceLocation.CODEC, "sound").forGetter(Line::sound),
                Codecs.optionalFieldOf(Codec.floatRange(0.5f, Camera.MAX_SECONDS), "duration").forGetter(Line::duration)
        ).apply(instance, Line::new));
    }

    /** A sound for the watcher, from where they are. */
    public record Sound(ResourceLocation sound, SoundSource source, float volume, float pitch) {
        public static final Codec<Sound> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("sound").forGetter(Sound::sound),
                Codecs.optionalFieldOf(dev.dzenthai.storybound.core.logic.action.WorldActions.SOUND_SOURCE_CODEC, "source", SoundSource.MASTER).forGetter(Sound::source),
                Codecs.optionalFieldOf(Codec.floatRange(0, 10), "volume", 1f).forGetter(Sound::volume),
                Codecs.optionalFieldOf(Codec.floatRange(0.5f, 2f), "pitch", 1f).forGetter(Sound::pitch)
        ).apply(instance, Sound::new));
    }

    /**
     * One shot: an anchor, the camera's flight against it, what happens meanwhile, how it follows the one before. Or,
     * with {@code dialogue} instead of a camera, a talk: the dialogue plays with its own camera, the anchor (an NPC or an
     * entity) as the one the player talks to, and the scene goes on with the next shot once it is over.
     */
    public record Shot(Anchor anchor, Optional<Anchor> fallback, Optional<Camera> camera, Optional<ResourceLocation> dialogue, List<Cue> during, Transition transition) {
        public static final Codec<Shot> CODEC = ExtraCodecs.validate(RecordCodecBuilder.<Shot>create(instance -> instance.group(
                Codecs.optionalFieldOf(Anchor.CODEC, "anchor", new PlayerAnchor()).forGetter(Shot::anchor),
                Codecs.optionalFieldOf(Anchor.CODEC, "fallback").forGetter(Shot::fallback),
                Codecs.optionalFieldOf(Camera.CODEC, "camera").forGetter(Shot::camera),
                Codecs.optionalFieldOf(ResourceLocation.CODEC, "dialogue").forGetter(Shot::dialogue),
                Codecs.optionalFieldOf(Cue.CODEC.listOf(), "during", List.of()).forGetter(Shot::during),
                Codecs.optionalFieldOf(Transition.CODEC, "transition", Transition.CUT).forGetter(Shot::transition)
        ).apply(instance, Shot::new)), shot -> shot.camera().isPresent() == shot.dialogue().isPresent()
                ? DataResult.error(() -> "A shot has either a 'camera' (a flight) or a 'dialogue' (a talk)")
                : DataResult.success(shot));

        public boolean talk() {
            return dialogue.isPresent();
        }
    }
}
