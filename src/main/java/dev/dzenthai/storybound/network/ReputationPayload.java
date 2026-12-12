package dev.dzenthai.storybound.network;

import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.client.ReputationHud;
import java.util.Optional;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import dev.dzenthai.storybound.platform.ByteBufCodecs;
import dev.dzenthai.storybound.platform.StreamCodec;
import dev.dzenthai.storybound.platform.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import dev.dzenthai.storybound.platform.IPayloadContext;

/**
 * An NPC's relationship scale for the HUD: with {@code focus} false, it changed by {@code delta} to {@code value}
 * (shown a few seconds); with {@code focus} true, the player talks with that NPC now (shown all the while), or, with no
 * scale, the talk ended.
 */
public record ReputationPayload(Optional<ResourceLocation> scale, Component name, int value, int delta, boolean focus) implements CustomPacketPayload {
    public static final Type<ReputationPayload> TYPE = new Type<>(Storybound.id("reputation"));
    public static final StreamCodec<FriendlyByteBuf, ReputationPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.optional(ByteBufCodecs.RESOURCE_LOCATION), ReputationPayload::scale,
            ByteBufCodecs.COMPONENT, ReputationPayload::name,
            ByteBufCodecs.VAR_INT, ReputationPayload::value,
            ByteBufCodecs.VAR_INT, ReputationPayload::delta,
            ByteBufCodecs.BOOL, ReputationPayload::focus,
            ReputationPayload::new);

    @Override
    public Type<ReputationPayload> type() {
        return TYPE;
    }

    public static void handleOnClient(ReputationPayload payload, IPayloadContext context) {
        ReputationHud.apply(payload);
    }
}
