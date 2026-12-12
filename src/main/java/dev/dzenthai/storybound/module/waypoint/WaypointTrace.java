package dev.dzenthai.storybound.module.waypoint;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.phys.Vec3;
import dev.dzenthai.storybound.platform.Codecs;

/**
 * A waypoint's trail ({@code trace}), shown by its tracks or its scent instead of a marker. Either the points the author
 * walked ({@code "trace": [[x, y, z], ...]}, the target, a point, at its end), or found as the game goes
 * ({@code "trace": { }}): the real tracks of the creature the target finds (an entity, the nearest mob, an NPC, a
 * boss), optionally anchored to where the player observed a clue ({@code "from": "observed"}) or stood when the trail
 * began ({@code "from": "player"}).
 */
public sealed interface WaypointTrace {
    int MAX_POINTS = 512;

    /** Where a dynamic creature trail begins. */
    enum Origin implements StringRepresentable {
        /** Only the creature's own recorded steps since tracking began (default when omitted). */
        TRACKS("tracks"),
        /** Anchored at the exact block or entity the player just observed (fallback: player's current spot). */
        OBSERVED("observed"),
        /** Anchored where the player stood when the trail became active. */
        PLAYER("player");

        public static final Codec<Origin> CODEC = StringRepresentable.fromEnum(Origin::values);

        private final String name;

        Origin(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    /** The points the author walked, from start to end. */
    record Recorded(List<Vec3> points) implements WaypointTrace {}

    /** Found as the game goes: the creature's real tracks, optionally led from {@link #from}. */
    record Found(Origin from) implements WaypointTrace {
        public Found() {
            this(Origin.TRACKS);
        }
    }

    /** Dynamic creature trail options; empty {@code { }} defaults {@code from} to {@link Origin#TRACKS}. */
    Codec<Found> FOUND_CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codecs.optionalFieldOf(Origin.CODEC, "from", Origin.TRACKS).forGetter(Found::from)
    ).apply(instance, Found::new));

    Codec<WaypointTrace> CODEC = Codecs.either(Codecs.listOf(Vec3.CODEC, 0, MAX_POINTS), FOUND_CODEC).xmap(
            either -> either.map(Recorded::new, found -> found),
            trace -> trace instanceof Recorded recorded ? Either.left(recorded.points()) : Either.right((Found) trace));

    /** How a client draws a trail. */
    enum Kind {
        /** No trail: a marker. */
        NONE,
        /** The author's points, prints on any ground. */
        RECORDED,
        /** A creature's real steps, oldest first: prints on soft ground, the newest the brightest. */
        TRACKS
    }
}
