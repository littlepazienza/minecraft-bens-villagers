package bensvillagers;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.UUID;

/**
 * Server -> client packet: acknowledges whether a region edit was persisted.
 *
 * <p>The client treats a region edit as pending until this ack arrives. If it
 * never arrives (packet loss) the edit is retried automatically; if
 * {@code ok=false} the server could not store it and the client shows a clear
 * failure instead of silently reverting or pretending success.
 */
public record RegionEditAckPayload(UUID id, boolean ok) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<RegionEditAckPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(BensVillagersMod.MOD_ID, "region_edit_ack"));

    public static final StreamCodec<FriendlyByteBuf, RegionEditAckPayload> CODEC =
            StreamCodec.of(RegionEditAckPayload::write, RegionEditAckPayload::read);

    static RegionEditAckPayload read(FriendlyByteBuf buf) {
        try {
            UUID id = buf.readUUID();
            boolean ok = buf.readBoolean();
            MapPayload.drainBuffer(buf);
            return new RegionEditAckPayload(id, ok);
        } catch (Throwable t) {
            MapPayload.drainBuffer(buf);
            return new RegionEditAckPayload(new UUID(0, 0), false);
        }
    }

    static void write(FriendlyByteBuf buf, RegionEditAckPayload p) {
        buf.writeUUID(p.id());
        buf.writeBoolean(p.ok());
    }

    @Override
    public CustomPacketPayload.Type<RegionEditAckPayload> type() {
        return TYPE;
    }

    public static RegionEditAckPayload roundTrip(RegionEditAckPayload p) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        write(buf, p);
        byte[] bytes = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), bytes);
        return read(new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes)));
    }
}
