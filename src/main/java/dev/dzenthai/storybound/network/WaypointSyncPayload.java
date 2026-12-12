package dev.dzenthai.storybound.network;

import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.client.waypoint.ClientWaypoints;
import dev.dzenthai.storybound.module.waypoint.ClientWaypoint;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import dev.dzenthai.storybound.platform.ByteBufCodecs;
import dev.dzenthai.storybound.platform.StreamCodec;
import dev.dzenthai.storybound.platform.CustomPacketPayload;
import dev.dzenthai.storybound.platform.IPayloadContext;

/**
 * The waypoints a player sees. {@code full}: the whole list, replacing the client's (login, {@code /reload});
 * otherwise a delta: waypoints added or changed, and keys of those that disappeared.
 */
public record WaypointSyncPayload(boolean full, List<ClientWaypoint> changed, List<String> removed) implements CustomPacketPayload {
    public static final Type<WaypointSyncPayload> TYPE = new Type<>(Storybound.id("sync_waypoints"));
    public static final StreamCodec<FriendlyByteBuf, WaypointSyncPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, WaypointSyncPayload::full,
            ClientWaypoint.STREAM_CODEC.apply(ByteBufCodecs.list()), WaypointSyncPayload::changed,
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), WaypointSyncPayload::removed,
            WaypointSyncPayload::new);

    @Override
    public Type<WaypointSyncPayload> type() {
        return TYPE;
    }

    public static void handleOnClient(WaypointSyncPayload payload, IPayloadContext context) {
        ClientWaypoints.apply(payload.full(), payload.changed(), payload.removed());
    }
}
