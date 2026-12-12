package dev.dzenthai.storybound.network;

import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.client.ClientBosses;
import dev.dzenthai.storybound.module.boss.BossData;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import dev.dzenthai.storybound.platform.ByteBufCodecs;
import dev.dzenthai.storybound.platform.StreamCodec;
import dev.dzenthai.storybound.platform.CustomPacketPayload;
import dev.dzenthai.storybound.platform.IPayloadContext;

/** The bosses the player has met, with open sections and statistics; replaces what the client had. */
public record BossSyncPayload(List<BossData.Record> records) implements CustomPacketPayload {
    public static final Type<BossSyncPayload> TYPE = new Type<>(Storybound.id("sync_bosses"));
    public static final StreamCodec<FriendlyByteBuf, BossSyncPayload> STREAM_CODEC =
            BossData.Record.STREAM_CODEC.apply(ByteBufCodecs.list()).map(BossSyncPayload::new, BossSyncPayload::records);

    @Override
    public Type<BossSyncPayload> type() {
        return TYPE;
    }

    public static void handleOnClient(BossSyncPayload payload, IPayloadContext context) {
        ClientBosses.apply(payload.records());
    }
}
