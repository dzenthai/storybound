package dev.dzenthai.storybound.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ExtraCodecs;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class CodecsComponentTest {
    @BeforeAll
    static void bootstrap() {
        dev.dzenthai.storybound.TestBootstrap.ensure();
    }

    private static Component throughNbt(Component component) {
        Tag tag = Codecs.COMPONENT.encodeStart(NbtOps.INSTANCE, component).getOrThrow(false, Codecs.THROW);
        return Codecs.COMPONENT.parse(NbtOps.INSTANCE, tag).getOrThrow(false, Codecs.THROW);
    }

    @Test
    void boldComesBackFromNbt() {
        Component bold = Component.literal("Brann").withStyle(ChatFormatting.BOLD, ChatFormatting.GOLD);
        assertEquals(bold, throughNbt(bold));

        Tag tree = ExtraCodecs.COMPONENT.encodeStart(NbtOps.INSTANCE, bold).getOrThrow(false, Codecs.THROW);
        assertFalse(ExtraCodecs.COMPONENT.parse(NbtOps.INSTANCE, tree).getOrThrow(false, Codecs.THROW).getStyle().isBold(),
                "the JSON tree through NBT loses the flag: the reason for the string form");
    }

    @Test
    void keptAsAString() {
        assertInstanceOf(StringTag.class, Codecs.COMPONENT.encodeStart(NbtOps.INSTANCE, Component.literal("a")).getOrThrow(false, Codecs.THROW));
    }

    @Test
    void readsTheTreeForm() {
        Component page = Component.literal("page").withStyle(ChatFormatting.DARK_RED);
        Tag tree = ExtraCodecs.COMPONENT.encodeStart(NbtOps.INSTANCE, page).getOrThrow(false, Codecs.THROW);
        assertEquals(page, Codecs.COMPONENT.parse(NbtOps.INSTANCE, tree).getOrThrow(false, Codecs.THROW));
    }

    @Test
    void translationWithTextAndComponentArguments() {
        Component named = Component.translatable("block.minecraft.player_head.named", "Steve",
                Component.literal("x").withStyle(ChatFormatting.ITALIC));
        assertEquals(named, throughNbt(named));
    }

    @Test
    void readsAPlainStringInJson() {
        assertEquals(Component.literal("Hello"),
                Codecs.COMPONENT.parse(JsonOps.INSTANCE, new JsonPrimitive("Hello")).getOrThrow(false, Codecs.THROW));
    }
}
