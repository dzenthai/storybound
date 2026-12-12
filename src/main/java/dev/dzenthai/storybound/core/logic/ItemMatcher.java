package dev.dzenthai.storybound.core.logic;

import dev.dzenthai.storybound.platform.StackData;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import dev.dzenthai.storybound.platform.Codecs;
import net.minecraft.util.ExtraCodecs;

/** Exactly one of {@code "item": "minecraft:emerald"} or {@code "tag": "forge:gems"}, inlined into the owner object. */
public record ItemMatcher(Optional<Holder<Item>> item, Optional<TagKey<Item>> tag) {
    public static final MapCodec<ItemMatcher> MAP_CODEC = ExtraCodecs.validate(RecordCodecBuilder.<ItemMatcher>mapCodec(instance -> instance.group(
            Codecs.optionalFieldOf(StackData.ITEM_NON_AIR, "item").forGetter(ItemMatcher::item),
            Codecs.optionalFieldOf(TagKey.codec(Registries.ITEM), "tag").forGetter(ItemMatcher::tag)
    ).apply(instance, ItemMatcher::new)), matcher -> matcher.item().isPresent() != matcher.tag().isPresent()
            ? DataResult.success(matcher)
            : DataResult.error(() -> "Exactly one of 'item' or 'tag' is required"));

    public boolean test(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        if (item.isPresent()) {
            return stack.is(item.get());
        }
        return stack.is(tag.orElseThrow());
    }
}
