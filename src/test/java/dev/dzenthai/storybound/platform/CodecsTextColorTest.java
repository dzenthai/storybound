package dev.dzenthai.storybound.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.ChatFormatting;
import org.junit.jupiter.api.Test;

/** A colour in a document's style or in its text, read as Minecraft 1.21 reads one. */
class CodecsTextColorTest {
    @Test
    void hexAndNamesRead() {
        assertEquals(0x3A2410, Codecs.textColor("#3A2410").result().orElseThrow().getValue());
        assertEquals(0xFFFFFF, Codecs.textColor("#FFFFFF").result().orElseThrow().getValue());
        assertEquals(ChatFormatting.DARK_RED.getColor(), Codecs.textColor("dark_red").result().orElseThrow().getValue());
    }

    @Test
    void pastWhiteIsAnError() {
        assertTrue(Codecs.textColor("#1000000").error().orElseThrow().message().startsWith("Color value out of range"),
                "1.20.1's own reader takes this as a colour");
        assertTrue(Codecs.textColor("#-1").error().isPresent());
    }

    @Test
    void notAColourIsAnError() {
        assertTrue(Codecs.textColor("#xyz").error().orElseThrow().message().startsWith("Invalid color value"));
        assertTrue(Codecs.textColor("crimson").error().orElseThrow().message().startsWith("Invalid color name"));
    }
}
