package dev.dzenthai.storybound.client.waypoint;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.core.data.ColorCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;
import dev.dzenthai.storybound.platform.Codecs;

/**
 * How waypoint markers are drawn in the world, from {@code assets/<ns>/storybound/waypoint_styles/<path>.json}. One
 * look for every marker ({@code storybound:default}), which resource packs restyle. Sprites are GUI sprites drawn
 * light-on-transparent and tinted with the waypoint's colour; the icons carry their own hard shadow, the arrow's is
 * drawn by the mod as it turns. Whether off-screen markers get an edge arrow is the
 * player's setting; a style's older {@code edge} is ignored.
 *
 * @param size        the icon's size in GUI pixels, before the player's scale setting
 * @param fadeStart   farther than this (blocks), the marker starts fading
 * @param maxDistance farther than this it is hidden, unless its quest is tracked; 0 for no limit
 * @param hideWithin  closer than this the marker fades out: you have arrived
 */
public record WaypointStyle(ResourceLocation icon, ResourceLocation areaIcon, ResourceLocation eventIcon,
                            ResourceLocation questionIcon, ResourceLocation arrow,
                            int size, int textColor, int distanceColor,
                            NameMode name, boolean distance, float fadeStart, float maxDistance, float hideWithin) {
    public static final WaypointStyle FALLBACK = new WaypointStyle(
            Storybound.id("waypoint/marker"), Storybound.id("waypoint/area"), Storybound.id("waypoint/event"), Storybound.id("waypoint/question"),
            Storybound.id("waypoint/arrow"),
            11, 0xFFFFFFFF, 0xFFFFFFFF, NameMode.TRACKED, true, 96f, 768f, 4f);

    public static final Codec<WaypointStyle> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codecs.optionalFieldOf(ResourceLocation.CODEC, "icon", FALLBACK.icon).forGetter(WaypointStyle::icon),
            Codecs.optionalFieldOf(ResourceLocation.CODEC, "area_icon", FALLBACK.areaIcon).forGetter(WaypointStyle::areaIcon),
            Codecs.optionalFieldOf(ResourceLocation.CODEC, "event_icon", FALLBACK.eventIcon).forGetter(WaypointStyle::eventIcon),
            Codecs.optionalFieldOf(ResourceLocation.CODEC, "question_icon", FALLBACK.questionIcon).forGetter(WaypointStyle::questionIcon),
            Codecs.optionalFieldOf(ResourceLocation.CODEC, "arrow", FALLBACK.arrow).forGetter(WaypointStyle::arrow),
            Codecs.optionalFieldOf(Codec.intRange(4, 64), "size", FALLBACK.size).forGetter(WaypointStyle::size),
            Codecs.optionalFieldOf(ColorCodec.CODEC, "text_color", FALLBACK.textColor).forGetter(WaypointStyle::textColor),
            Codecs.optionalFieldOf(ColorCodec.CODEC, "distance_color", FALLBACK.distanceColor).forGetter(WaypointStyle::distanceColor),
            Codecs.optionalFieldOf(NameMode.CODEC, "name", FALLBACK.name).forGetter(WaypointStyle::name),
            Codecs.optionalFieldOf(Codec.BOOL, "distance", FALLBACK.distance).forGetter(WaypointStyle::distance),
            Codecs.optionalFieldOf(Codec.floatRange(0f, 100_000f), "fade_start", FALLBACK.fadeStart).forGetter(WaypointStyle::fadeStart),
            Codecs.optionalFieldOf(Codec.floatRange(0f, 100_000f), "max_distance", FALLBACK.maxDistance).forGetter(WaypointStyle::maxDistance),
            Codecs.optionalFieldOf(Codec.floatRange(0f, 64f), "hide_within", FALLBACK.hideWithin).forGetter(WaypointStyle::hideWithin)
    ).apply(instance, WaypointStyle::new));

    /** When the waypoint's name shows under its icon. */
    public enum NameMode implements StringRepresentable {
        ALWAYS("always"),
        /** When the player looks near it. */
        NEAR_CROSSHAIR("near_crosshair"),
        /** Always for the tracked quest's waypoints, near the crosshair for the rest. */
        TRACKED("tracked"),
        NEVER("never");

        public static final Codec<NameMode> CODEC = StringRepresentable.fromEnum(NameMode::values);

        private final String name;

        NameMode(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }
}
