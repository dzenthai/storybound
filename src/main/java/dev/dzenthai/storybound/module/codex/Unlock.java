package dev.dzenthai.storybound.module.codex;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.dzenthai.storybound.core.logic.Condition;
import dev.dzenthai.storybound.core.logic.LogicCodecs;
import dev.dzenthai.storybound.core.logic.condition.LogicConditions;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import dev.dzenthai.storybound.platform.Codecs;

/**
 * When a part of a Codex or Bosses entry opens: {@code { "on": ["seen", "killed"], "count": 5, "conditions": ... }}.
 * Any of the sources reaching {@code count} (sightings or kills; a read counts once) opens it, if the conditions hold then.
 */
public record Unlock(List<Source> on, int count, Condition conditions) {
    /** Clients do not learn how a part opens. */
    public static final Unlock HIDDEN = new Unlock(List.of(), 1, LogicConditions.ALWAYS);

    public static final Codec<Unlock> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Source.CODEC.listOf().fieldOf("on").forGetter(Unlock::on),
            Codecs.optionalFieldOf(Codec.intRange(1, 100_000), "count", 1).forGetter(Unlock::count),
            Codecs.optionalFieldOf(LogicCodecs.CONDITION, "conditions", LogicConditions.ALWAYS).forGetter(Unlock::conditions)
    ).apply(instance, Unlock::new));

    public static Unlock on(Source source) {
        return new Unlock(List.of(source), 1, LogicConditions.ALWAYS);
    }

    /**
     * {@code seen}, {@code killed}, {@code visited} (entered the entry's place), {@code observed:<seconds>} (studied:
     * looked straight at the creature that long, see {@code observed}; {@code observed} alone is 5 seconds),
     * {@code read:<document>} or {@code manual} (only actions, commands and scripts).
     */
    public sealed interface Source {
        Source SEEN = new Seen();
        Source KILLED = new Killed();
        Source VISITED = new Visited();
        Source MANUAL = new Manual();

        Codec<Source> CODEC = Codec.STRING.comapFlatMap(Source::parse, Source::serialize);

        private static DataResult<Source> parse(String value) {
            return switch (value) {
                case "seen" -> DataResult.success(SEEN);
                case "killed" -> DataResult.success(KILLED);
                case "visited" -> DataResult.success(VISITED);
                case "manual" -> DataResult.success(MANUAL);
                case "observed" -> DataResult.success(new Observed(Observed.DEFAULT_TIME));
                default -> {
                    if (value.startsWith("observed:")) {
                        try {
                            float seconds = Float.parseFloat(value.substring("observed:".length()));
                            yield seconds >= 0.25f && seconds <= 600f ? DataResult.success(new Observed(seconds))
                                    : DataResult.error(() -> "Observing takes 0.25 to 600 seconds, not " + value);
                        } catch (NumberFormatException e) {
                            yield DataResult.error(() -> "Bad number of seconds in " + value);
                        }
                    }
                    if (value.startsWith("read:")) {
                        ResourceLocation document = ResourceLocation.tryParse(value.substring(5));
                        yield document != null ? DataResult.success(new Read(document)) : DataResult.error(() -> "Bad document id in " + value);
                    }
                    yield DataResult.error(() -> "Unknown unlock source '" + value + "': use seen, killed, visited, observed:<seconds>, read:<document> or manual");
                }
            };
        }

        private static String serialize(Source source) {
            if (source instanceof Seen) {
                return "seen";
            }
            if (source instanceof Killed) {
                return "killed";
            }
            if (source instanceof Visited) {
                return "visited";
            }
            if (source instanceof Manual) {
                return "manual";
            }
            if (source instanceof Read read) {
                return "read:" + read.document();
            }
            Observed observed = (Observed) source;
            return "observed:" + (observed.seconds() == Math.rint(observed.seconds())
                    ? String.valueOf((long) observed.seconds()) : String.valueOf(observed.seconds()));
        }

        record Seen() implements Source {}

        record Killed() implements Source {}

        /** Visited: the player entered the Codex entry's {@code place} (structure, biome, POI, dimension or area). */
        record Visited() implements Source {}

        record Manual() implements Source {}

        record Read(ResourceLocation document) implements Source {}

        /** Studied: the player looked straight at the creature for {@code seconds}; once is enough, as a read. */
        record Observed(float seconds) implements Source {
            public static final float DEFAULT_TIME = 5;
        }
    }
}
