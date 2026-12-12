package bensvillagers;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Client -> server packet telling the server whether this player's map overlay
 * is currently open. The server only gathers + streams map data to players who
 * have the map open, instead of re-syncing every player every second.
 */
public record MapViewPayload(boolean open) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<MapViewPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(BensVillagersMod.MOD_ID, "map_view"));

    public static final StreamCodec<FriendlyByteBuf, MapViewPayload> CODEC =
            StreamCodec.of(MapViewPayload::write, MapViewPayload::read);

    static MapViewPayload read(FriendlyByteBuf buf) {
        try {
            boolean open = buf.readableBytes() > 0 && buf.readBoolean();
            MapPayload.drainBuffer(buf);
            return new MapViewPayload(open);
        } catch (Throwable t) {
            MapPayload.drainBuffer(buf);
            return new MapViewPayload(false);
        }
    }

    static void write(FriendlyByteBuf buf, MapViewPayload payload) {
        buf.writeBoolean(payload.open);
    }

    @Override
    public CustomPacketPayload.Type<MapViewPayload> type() {
        return TYPE;
    }

    /** Round-trip the packet through a FriendlyByteBuf (used by tests). */
    public static MapViewPayload roundTrip(MapViewPayload payload) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        write(buf, payload);
        byte[] bytes = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), bytes);
        return read(new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes)));
    }
}