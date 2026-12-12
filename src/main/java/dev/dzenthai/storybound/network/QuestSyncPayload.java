package dev.dzenthai.storybound.network;

import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.client.ClientQuests;
import dev.dzenthai.storybound.core.state.QuestProgress;
import dev.dzenthai.storybound.module.quest.DifficultyScale;
import dev.dzenthai.storybound.module.quest.QuestRewardData;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.FriendlyByteBuf;
import dev.dzenthai.storybound.platform.ByteBufCodecs;
import dev.dzenthai.storybound.platform.StreamCodec;
import dev.dzenthai.storybound.platform.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import dev.dzenthai.storybound.platform.IPayloadContext;

/**
 * Every known quest of the receiving player (from whatever scope each quest uses), the pinned ones (the main one
 * first), the difficulty scale, the rewards waiting to be claimed and what each quest gave last.
 */
public record QuestSyncPayload(Map<ResourceLocation, QuestProgress> quests, List<ResourceLocation> pinned, DifficultyScale difficulty,
                               List<QuestRewardData.Pending> rewards, List<QuestRewardData.Received> received,
                               Map<ResourceLocation, DifficultyScale> questScales) implements CustomPacketPayload {
    public static final Type<QuestSyncPayload> TYPE = new Type<>(Storybound.id("sync_quests"));
    public static final StreamCodec<FriendlyByteBuf, QuestSyncPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.<FriendlyByteBuf, ResourceLocation, QuestProgress, Map<ResourceLocation, QuestProgress>>map(
                    LinkedHashMap::new, ByteBufCodecs.RESOURCE_LOCATION, QuestProgress.STREAM_CODEC), QuestSyncPayload::quests,
            ByteBufCodecs.RESOURCE_LOCATION.apply(ByteBufCodecs.list()), QuestSyncPayload::pinned,
            DifficultyScale.STREAM_CODEC, QuestSyncPayload::difficulty,
            QuestRewardData.LIST_STREAM_CODEC, QuestSyncPayload::rewards,
            QuestRewardData.RECEIVED_STREAM_CODEC, QuestSyncPayload::received,
            ByteBufCodecs.<FriendlyByteBuf, ResourceLocation, DifficultyScale, Map<ResourceLocation, DifficultyScale>>map(
                    LinkedHashMap::new, ByteBufCodecs.RESOURCE_LOCATION, DifficultyScale.STREAM_CODEC), QuestSyncPayload::questScales,
            QuestSyncPayload::new);

    @Override
    public Type<QuestSyncPayload> type() {
        return TYPE;
    }

    public static void handleOnClient(QuestSyncPayload payload, IPayloadContext context) {
        DifficultyScale.setAll(payload.difficulty(), payload.questScales());
        ClientQuests.apply(payload.quests(), payload.pinned(), payload.rewards(), payload.received());
    }
}
