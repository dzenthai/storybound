package dev.dzenthai.storybound.client.document;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.client.UiPalette;
import java.util.Optional;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.ResourceLocation;
import dev.dzenthai.storybound.platform.Codecs;

/**
 * How a document looks: {@code assets/<ns>/storybound/styles/<id>.json}. The texture is drawn at
 * {@code width × height}; for books it is the whole two-page spread.
 *
 * @param paper the paper's colour behind the text, which the scroll arrows' band fades the lines into
 */
public record DocumentStyle(ResourceLocation texture, int width, int height, Optional<Integer> textureWidth, Optional<Integer> textureHeight,
                            Padding padding, ResourceLocation font, int color, int lineHeight, boolean showTitle,
                            Optional<ResourceLocation> openSound, Optional<ResourceLocation> turnSound, int paper) {
    private static final Codec<Integer> COLOR_CODEC = Codec.STRING.comapFlatMap(
            value -> Optional.ofNullable(TextColor.parseColor(value)).map(color -> DataResult.success(color.getValue())).orElseGet(() -> DataResult.error(() -> "Not a colour: " + value)),
            value -> String.format("#%06x", value & 0xFFFFFF));

    public static final Codec<DocumentStyle> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            ResourceLocation.CODEC.fieldOf("texture").forGetter(DocumentStyle::texture),
            Codec.intRange(16, 1024).fieldOf("width").forGetter(DocumentStyle::width),
            Codec.intRange(16, 1024).fieldOf("height").forGetter(DocumentStyle::height),
            Codecs.optionalFieldOf(Codec.intRange(1, 4096), "texture_width").forGetter(DocumentStyle::textureWidth),
            Codecs.optionalFieldOf(Codec.intRange(1, 4096), "texture_height").forGetter(DocumentStyle::textureHeight),
            Codecs.optionalFieldOf(Padding.CODEC, "padding", Padding.DEFAULT).forGetter(DocumentStyle::padding),
            Codecs.optionalFieldOf(ResourceLocation.CODEC, "font", new ResourceLocation("default")).forGetter(DocumentStyle::font),
            Codecs.optionalFieldOf(COLOR_CODEC, "color", UiPalette.INK).forGetter(DocumentStyle::color),
            Codecs.optionalFieldOf(Codec.intRange(6, 64), "line_height", 10).forGetter(DocumentStyle::lineHeight),
            Codecs.optionalFieldOf(Codec.BOOL, "show_title", true).forGetter(DocumentStyle::showTitle),
            Codecs.optionalFieldOf(ResourceLocation.CODEC, "open_sound").forGetter(DocumentStyle::openSound),
            Codecs.optionalFieldOf(ResourceLocation.CODEC, "turn_sound").forGetter(DocumentStyle::turnSound),
            Codecs.optionalFieldOf(COLOR_CODEC, "paper", UiPalette.PAPER).forGetter(DocumentStyle::paper)
    ).apply(instance, DocumentStyle::new));

    /** The letter's sheet, as in {@code styles/parchment.json}, for a document whose style cannot be found. */
    public static final DocumentStyle FALLBACK = new DocumentStyle(Storybound.id("textures/gui/document/parchment.png"), 320, 305,
            Optional.empty(), Optional.empty(), new Padding(64, 64, 64, 163), new ResourceLocation("default"), UiPalette.INK, 13, false,
            Optional.empty(), Optional.empty(), UiPalette.PAPER);

    public int textureWidthOrSize() {
        return textureWidth.orElse(width);
    }

    public int textureHeightOrSize() {
        return textureHeight.orElse(height);
    }

    public record Padding(int left, int top, int right, int bottom) {
        public static final Padding DEFAULT = new Padding(16, 16, 16, 20);
        public static final Codec<Padding> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codecs.optionalFieldOf(Codec.intRange(0, 256), "left", DEFAULT.left()).forGetter(Padding::left),
                Codecs.optionalFieldOf(Codec.intRange(0, 256), "top", DEFAULT.top()).forGetter(Padding::top),
                Codecs.optionalFieldOf(Codec.intRange(0, 256), "right", DEFAULT.right()).forGetter(Padding::right),
                Codecs.optionalFieldOf(Codec.intRange(0, 256), "bottom", DEFAULT.bottom()).forGetter(Padding::bottom)
        ).apply(instance, Padding::new));
    }
}
