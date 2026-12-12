package dev.dzenthai.storybound.platform;

import dev.dzenthai.storybound.Storybound;
import io.netty.buffer.Unpooled;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor.PacketTarget;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * The mod's one network channel. Every packet travels as its id and its codec's bytes; one too long for a single
 * custom payload packet (32767 bytes to the server, 1 MiB to a client) is cut into frames and put back together on
 * the other side. Handlers run on the game's main thread.
 */
public final class PayloadChannel {
    private static final int TO_SERVER_FRAME = 30_000;
    private static final int TO_CLIENT_FRAME = 1_000_000;
    /** The most a client may send in one packet; a story's longest editor save stays far below it. */
    private static final int MAX_FROM_CLIENT = 8 << 20;
    private static final UUID CLIENT_KEY = new UUID(0, 0);

    private static final Map<ResourceLocation, Entry<?>> ENTRIES = new HashMap<>();
    private static final Map<UUID, Pending> PENDING = new ConcurrentHashMap<>();
    private static SimpleChannel channel;

    private PayloadChannel() {}

    /** Opens the channel; a client and a server talk only when both have the same {@code version}. */
    public static void open(String version, Consumer<PayloadRegistrar> registrations) {
        channel = NetworkRegistry.ChannelBuilder.named(Storybound.id("main"))
                .networkProtocolVersion(() -> version)
                .clientAcceptedVersions(version::equals)
                .serverAcceptedVersions(version::equals)
                .simpleChannel();
        channel.messageBuilder(Frame.class, 0)
                .encoder(Frame::write)
                .decoder(Frame::read)
                .consumerMainThread(PayloadChannel::receive)
                .add();
        registrations.accept(new PayloadRegistrar());
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> PENDING.remove(event.getEntity().getUUID()));
    }

    static <T extends CustomPacketPayload> void register(CustomPacketPayload.Type<T> type, StreamCodec<? super FriendlyByteBuf, T> codec,
            BiConsumer<T, IPayloadContext> handler, boolean toClient) {
        if (ENTRIES.put(type.id(), new Entry<>(codec, handler, toClient)) != null) {
            throw new IllegalStateException("Packet " + type.id() + " registered twice");
        }
    }

    /** Whether {@code player}'s client has this channel: fake players and GameTest mock players never do. */
    public static boolean reaches(ServerPlayer player) {
        return channel != null && player.connection != null && player.connection.connection != null
                && channel.isRemotePresent(player.connection.connection);
    }

    static void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
        if (!reaches(player)) {
            return;
        }
        PacketTarget target = net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player);
        for (Frame frame : frames(payload, TO_CLIENT_FRAME)) {
            channel.send(target, frame);
        }
    }

    static void sendToServer(CustomPacketPayload payload) {
        if (channel == null || ClientPlatform.player() == null) {
            return;
        }
        for (Frame frame : frames(payload, TO_SERVER_FRAME)) {
            channel.sendToServer(frame);
        }
    }

    @SuppressWarnings("unchecked")
    private static Frame[] frames(CustomPacketPayload payload, int frameSize) {
        Entry<CustomPacketPayload> entry = (Entry<CustomPacketPayload>) ENTRIES.get(payload.type().id());
        if (entry == null) {
            throw new IllegalStateException("Packet " + payload.type().id() + " is not registered");
        }
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        buffer.writeResourceLocation(payload.type().id());
        entry.codec().encode(buffer, payload);
        byte[] bytes = new byte[buffer.readableBytes()];
        buffer.readBytes(bytes);
        int count = Math.max(1, (bytes.length + frameSize - 1) / frameSize);
        Frame[] frames = new Frame[count];
        for (int i = 0; i < count; i++) {
            frames[i] = new Frame(i, count, Arrays.copyOfRange(bytes, i * frameSize, Math.min(bytes.length, (i + 1) * frameSize)));
        }
        return frames;
    }

    private static void receive(Frame frame, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        boolean onServer = context.getDirection().getReceptionSide().isServer();
        ServerPlayer sender = context.getSender();
        if (onServer && sender == null) {
            return;
        }
        byte[] bytes = assemble(onServer ? sender.getUUID() : CLIENT_KEY, frame, onServer);
        if (bytes == null) {
            return;
        }
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes));
        ResourceLocation id = buffer.readResourceLocation();
        Entry<?> entry = ENTRIES.get(id);
        if (entry == null || entry.toClient() == onServer) {
            Storybound.LOGGER.warn("Storybound: dropped packet {} sent the wrong way or unknown", id);
            return;
        }
        Player player = onServer ? sender : ClientPlatform.player();
        if (player == null) {
            return;
        }
        // Forge runs this inside a future nobody reads: without the catch an error would leave no trace.
        try {
            entry.handle(buffer, player);
        } catch (RuntimeException e) {
            Storybound.LOGGER.error("Storybound: failed to handle packet {}", id, e);
        }
    }

    /** The whole packet once its last frame is in, otherwise null. */
    private static byte[] assemble(UUID from, Frame frame, boolean fromClient) {
        if (frame.count() == 1) {
            PENDING.remove(from);
            return frame.bytes();
        }
        Pending pending = PENDING.get(from);
        if (frame.index() == 0) {
            pending = new Pending(frame.count());
            PENDING.put(from, pending);
        }
        if (pending == null || pending.count != frame.count() || pending.next != frame.index()) {
            PENDING.remove(from);
            Storybound.LOGGER.warn("Storybound: dropped a packet frame out of order");
            return null;
        }
        pending.bytes.writeBytes(frame.bytes());
        pending.next++;
        if (fromClient && pending.bytes.size() > MAX_FROM_CLIENT) {
            PENDING.remove(from);
            Storybound.LOGGER.warn("Storybound: dropped a packet over {} bytes from a client", MAX_FROM_CLIENT);
            return null;
        }
        if (pending.next < pending.count) {
            return null;
        }
        PENDING.remove(from);
        return pending.bytes.toByteArray();
    }

    private record Entry<T extends CustomPacketPayload>(StreamCodec<? super FriendlyByteBuf, T> codec,
            BiConsumer<T, IPayloadContext> handler, boolean toClient) {
        void handle(FriendlyByteBuf buffer, Player player) {
            T payload = codec.decode(buffer);
            handler.accept(payload, new IPayloadContext() {
                @Override
                public Player player() {
                    return player;
                }

                @Override
                public void enqueueWork(Runnable task) {
                    task.run();
                }
            });
        }
    }

    private static final class Pending {
        final int count;
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int next;

        Pending(int count) {
            this.count = count;
        }
    }

    /** One frame on the wire: frame {@code index} of {@code count}. */
    record Frame(int index, int count, byte[] bytes) {
        void write(FriendlyByteBuf buffer) {
            buffer.writeVarInt(index);
            buffer.writeVarInt(count);
            buffer.writeByteArray(bytes);
        }

        static Frame read(FriendlyByteBuf buffer) {
            int index = buffer.readVarInt();
            int count = buffer.readVarInt();
            return new Frame(index, count, buffer.readByteArray(TO_CLIENT_FRAME));
        }
    }
}
