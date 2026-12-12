package dev.dzenthai.storybound.module.waypoint;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.dzenthai.storybound.core.data.ColorCodec;
import dev.dzenthai.storybound.core.logic.Condition;
import dev.dzenthai.storybound.core.logic.LogicCodecs;
import dev.dzenthai.storybound.core.logic.condition.LogicConditions;
import dev.dzenthai.storybound.core.text.StoryText;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.resources.ResourceLocation;
import dev.dzenthai.storybound.platform.Codecs;

/**
 * {@code data/<ns>/storybound/waypoints/<path>.json}: a waypoint every player may see, when its conditions pass and,
 * if it is bound to a quest, while that quest is active (at {@code stage}, if given). Quest stages can also list
 * waypoints of their own ({@code waypoints} in a stage). Never sent to clients as such: they get only what they see.
 *
 * @param radius an area (a search zone) instead of a point, in blocks; 0 for a point
 * @param look   how an area shows (its radius by the name, its edge on the ground)
 * @param color  the marker in the world (its icon, name, edge arrow and a search area's ring) and the waypoint on the
 *               maps; {@link #DEFAULT_COLOR} keeps the marker's own look. Xaero's Minimap shows only {@link #PALETTE}
 * @param trace  a trail of prints on the ground instead of a marker ({@link WaypointTrace}): no icon, no edge arrow,
 *               nothing on the maps
 */
public record WaypointDefinition(StoryText name, WaypointTarget target, int color, Condition conditions,
                                 Optional<ResourceLocation> quest, Optional<String> stage, float radius, AreaLook look,
                                 Optional<WaypointTrace> trace) {
    public static final int DEFAULT_COLOR = 0xFFE8C66A;
    /**
     * The colours a waypoint offers: Minecraft's 16 text colours, the only ones Xaero's Minimap shows (any other is
     * shown there as the nearest of them, while JourneyMap and the markers in the world show it as it is). The dev
     * mode's colour window offers them as presets and shows what Xaero will show.
     */
    public static final List<Integer> PALETTE = Arrays.stream(ChatFormatting.values())
            .filter(ChatFormatting::isColor).map(format -> 0xFF000000 | format.getColor()).toList();

    public static final Codec<WaypointDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            StoryText.CODEC.fieldOf("name").forGetter(WaypointDefinition::name),
            WaypointTarget.CODEC.fieldOf("target").forGetter(WaypointDefinition::target),
            Codecs.optionalFieldOf(ColorCodec.CODEC, "color", DEFAULT_COLOR).forGetter(WaypointDefinition::color),
            Codecs.optionalFieldOf(LogicCodecs.CONDITION, "conditions", LogicConditions.ALWAYS).forGetter(WaypointDefinition::conditions),
            Codecs.optionalFieldOf(ResourceLocation.CODEC, "quest").forGetter(WaypointDefinition::quest),
            Codecs.optionalFieldOf(Codec.STRING, "stage").forGetter(WaypointDefinition::stage),
            Codecs.optionalFieldOf(Codec.floatRange(0f, 1024f), "radius", 0f).forGetter(WaypointDefinition::radius),
            AreaLook.MAP_CODEC.forGetter(WaypointDefinition::look),
            Codecs.optionalFieldOf(WaypointTrace.CODEC, "trace").forGetter(WaypointDefinition::trace)
    ).apply(instance, WaypointDefinition::new));

    /**
     * The colours the dev mode offers, which look the same in the world, in Xaero's Minimap and in JourneyMap: the
     * default and Minecraft's light text colours (markers show a darker colour raised, and Xaero has only the 16 text
     * colours).
     */
    public static final List<Integer> MARKER_COLORS = List.of(DEFAULT_COLOR,
            0xFF000000 | ChatFormatting.GOLD.getColor(), 0xFF000000 | ChatFormatting.YELLOW.getColor(),
            0xFF000000 | ChatFormatting.GREEN.getColor(), 0xFF000000 | ChatFormatting.DARK_AQUA.getColor(),
            0xFF000000 | ChatFormatting.AQUA.getColor(), 0xFF000000 | ChatFormatting.RED.getColor(),
            0xFF000000 | ChatFormatting.LIGHT_PURPLE.getColor(), 0xFF000000 | ChatFormatting.GRAY.getColor(),
            0xFF000000 | ChatFormatting.WHITE.getColor());

    /** {@code default}, or the name of the text colour it is ({@code gold}...), or {@code own}. For the dev mode. */
    public static String colorName(int color) {
        if (color == DEFAULT_COLOR) {
            return "default";
        }
        return Arrays.stream(ChatFormatting.values()).filter(format -> format.isColor() && (0xFF000000 | format.getColor()) == color)
                .map(ChatFormatting::getName).findFirst().orElse("own");
    }

    /** The colour of {@link #PALETTE} nearest to {@code color}, as Xaero's Minimap shows it. */
    public static int nearestInPalette(int color) {
        int best = PALETTE.get(0);
        long bestDistance = Long.MAX_VALUE;
        for (int candidate : PALETTE) {
            long dr = ((candidate >> 16) & 0xFF) - ((color >> 16) & 0xFF);
            long dg = ((candidate >> 8) & 0xFF) - ((color >> 8) & 0xFF);
            long db = (candidate & 0xFF) - (color & 0xFF);
            long distance = dr * dr + dg * dg + db * db;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = candidate;
            }
        }
        return best;
    }
}
