package dev.dzenthai.storybound.module.quest;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.FriendlyByteBuf;
import dev.dzenthai.storybound.platform.ByteBufCodecs;
import dev.dzenthai.storybound.platform.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import dev.dzenthai.storybound.platform.Attachments;
import dev.dzenthai.storybound.platform.Codecs;

/**
 * Quest rewards waiting for the player to claim them in the Journal (attachment {@code storybound:quest_rewards}):
 * personal even for a party quest, kept through death, one entry per completion (a repeatable quest may have several).
 * Also what each quest gave the player the last time, so the Journal can show it after the claim.
 */
public record QuestRewardData(List<Pending> pending, List<Received> received) {
    public static final QuestRewardData EMPTY = new QuestRewardData(List.of(), List.of());
    private static final Codec<QuestRewardData> OBJECT = RecordCodecBuilder.create(instance -> instance.group(
            Codecs.optionalFieldOf(Pending.CODEC.listOf(), "pending", List.of()).forGetter(QuestRewardData::pending),
            Codecs.optionalFieldOf(Received.CODEC.listOf(), "received", List.of()).forGetter(QuestRewardData::received)
    ).apply(instance, QuestRewardData::new));
    /** Older saves hold only the waiting list. */
    public static final Codec<QuestRewardData> CODEC = Codecs.withAlternative(OBJECT,
            Pending.CODEC.listOf().xmap(pending -> new QuestRewardData(pending, List.of()), QuestRewardData::pending));

    public QuestRewardData {
        pending = List.copyOf(pending);
        received = List.copyOf(received);
    }

    /** @param loot what the quest's loot table gave when it was completed */
    public record Pending(ResourceLocation quest, List<ItemStack> loot) {
        public static final Codec<Pending> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("quest").forGetter(Pending::quest),
                Codecs.optionalFieldOf(ItemStack.CODEC.listOf(), "loot", List.of()).forGetter(Pending::loot)
        ).apply(instance, Pending::new));
        public static final StreamCodec<FriendlyByteBuf, Pending> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.RESOURCE_LOCATION, Pending::quest,
                ByteBufCodecs.ITEM_STACK_LIST, Pending::loot,
                Pending::new);

        public Pending {
            loot = List.copyOf(loot);
        }
    }

    /** @param items every stack given: the items, the one chosen, the loot rolled */
    public record Received(ResourceLocation quest, List<ItemStack> items, int xp) {
        public static final Codec<Received> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("quest").forGetter(Received::quest),
                Codecs.optionalFieldOf(ItemStack.CODEC.listOf(), "items", List.of()).forGetter(Received::items),
                Codecs.optionalFieldOf(Codec.INT, "xp", 0).forGetter(Received::xp)
        ).apply(instance, Received::new));
        public static final StreamCodec<FriendlyByteBuf, Received> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.RESOURCE_LOCATION, Received::quest,
                ByteBufCodecs.ITEM_STACK_LIST, Received::items,
                ByteBufCodecs.VAR_INT, Received::xp,
                Received::new);

        public Received {
            items = List.copyOf(items);
        }
    }

    /** The waiting rewards as the quest sync sends them. */
    public static final StreamCodec<FriendlyByteBuf, List<Pending>> LIST_STREAM_CODEC = Pending.STREAM_CODEC.apply(ByteBufCodecs.list());
    /** The rewards received as the quest sync sends them. */
    public static final StreamCodec<FriendlyByteBuf, List<Received>> RECEIVED_STREAM_CODEC = Received.STREAM_CODEC.apply(ByteBufCodecs.list());

    public static QuestRewardData of(ServerPlayer player) {
        return Attachments.getData(player, QuestRegistries.REWARDS);
    }

    static void add(ServerPlayer player, Pending pending) {
        List<Pending> next = new ArrayList<>(of(player).pending());
        next.add(pending);
        Attachments.setData(player, QuestRegistries.REWARDS, new QuestRewardData(next, of(player).received()));
    }

    static Optional<Pending> first(ServerPlayer player, ResourceLocation quest) {
        return of(player).pending().stream().filter(pending -> pending.quest().equals(quest)).findFirst();
    }

    static void remove(ServerPlayer player, Pending pending) {
        List<Pending> next = new ArrayList<>(of(player).pending());
        next.remove(pending);
        Attachments.setData(player, QuestRegistries.REWARDS, new QuestRewardData(next, of(player).received()));
    }

    /** Keeps what the quest gave, in place of what it gave before (a repeatable quest shows its last time). */
    static void receive(ServerPlayer player, Received received) {
        List<Received> next = new ArrayList<>(of(player).received());
        next.removeIf(old -> old.quest().equals(received.quest()));
        next.add(received);
        Attachments.setData(player, QuestRegistries.REWARDS, new QuestRewardData(of(player).pending(), next));
    }

    public Optional<Received> received(ResourceLocation quest) {
        return received.stream().filter(entry -> entry.quest().equals(quest)).findFirst();
    }
}
