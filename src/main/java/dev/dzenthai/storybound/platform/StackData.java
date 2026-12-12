package dev.dzenthai.storybound.platform;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Item stacks in story files. An item's extra data is its NBT tag, written under {@code "components"}; a stack is
 * {@code { "id": ..., "count": ..., "components": { ... } }} or just its item id.
 */
public final class StackData {
    public static final Codec<Holder<Item>> ITEM_NON_AIR = ExtraCodecs.validate(BuiltInRegistries.ITEM.holderByNameCodec(),
            item -> item.value() == Items.AIR ? DataResult.error(() -> "Item must not be minecraft:air") : DataResult.success(item));
    /** An item's extra data; empty for none. */
    public static final Codec<CompoundTag> TAG = CompoundTag.CODEC;
    public static final Codec<ItemStack> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            ITEM_NON_AIR.fieldOf("id").forGetter(ItemStack::getItemHolder),
            // As the game's own stack codec in 1.21: a count that is missing or out of range reads as 1.
            Codec.intRange(1, 99).fieldOf("count").orElse(1).forGetter(ItemStack::getCount),
            Codecs.optionalFieldOf(TAG, "components", new CompoundTag()).forGetter(StackData::tag)
    ).apply(instance, StackData::stack));
    /** Just the item id: one of it. */
    public static final Codec<ItemStack> SIMPLE_CODEC = ITEM_NON_AIR.xmap(item -> new ItemStack(item), ItemStack::getItemHolder);

    private StackData() {}

    /** {@code count} of the item, with a copy of {@code tag} when it is not empty. */
    public static ItemStack stack(Holder<Item> item, int count, CompoundTag tag) {
        ItemStack stack = new ItemStack(item, count);
        if (!tag.isEmpty()) {
            stack.setTag(tag.copy());
        }
        return stack;
    }

    /** A copy of the stack's tag; empty for none. */
    public static CompoundTag tag(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return tag == null ? new CompoundTag() : tag.copy();
    }
}
