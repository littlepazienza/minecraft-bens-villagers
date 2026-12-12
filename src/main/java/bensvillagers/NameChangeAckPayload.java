package bensvillagers;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.UUID;

/**
 * Server -> client packet: acknowledges whether a name edit was persisted.
 *
 * <p>The client treats a rename as pending until this ack arrives: if the packet
 * never gets there (loss) it is retried automatically; if the server cannot store
 * it ({@code ok=false}) the client shows a clear failure instead of silently
 * reverting or pretending success.
 *
 * <p>Echoes the same key fields as {@link NameChangePayload} so the client can
 * match an ack to its original edit.
 */
public record NameChangeAckPayload(int kind, int id, UUID uuid, String key, String name, boolean ok)
        implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<NameChangeAckPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(BensVillagersMod.MOD_ID, "name_change_ack"));

    public static final StreamCodec<FriendlyByteBuf, NameChangeAckPayload> CODEC =
            StreamCodec.of(NameChangeAckPayload::write, NameChangeAckPayload::read);

    static NameChangeAckPayload read(FriendlyByteBuf buf) {
        try {
            int kind = buf.readByte();
            int id = 0;
            UUID uuid = null;
            String key = "";
            if (kind == 1) id = buf.readInt();
            else if (kind == 2) uuid = buf.readUUID();
            else if (kind == 3) key = buf.readUtf(64);
            String name = buf.readUtf(64);
            boolean ok = buf.readBoolean();
            MapPayload.drainBuffer(buf);
            return new NameChangeAckPayload(kind, id, uuid, key, name, ok);
        } catch (Throwable t) {
            MapPayload.drainBuffer(buf);
            return new NameChangeAckPayload(0, 0, null, "", "", false);
        }
    }

    static void write(FriendlyByteBuf buf, NameChangeAckPayload p) {
        buf.writeByte(p.kind());
        if (p.kind() == 1) buf.writeInt(p.id());
        else if (p.kind() == 2) buf.writeUUID(p.uuid());
        else if (p.kind() == 3) buf.writeUtf(p.key(), 64);
        buf.writeUtf(p.name(), 64);
        buf.writeBoolean(p.ok());
    }

    @Override
    public CustomPacketPayload.Type<NameChangeAckPayload> type() {
        return TYPE;
    }

    /** Round-trip through a FriendlyByteBuf (used by tests). */
    public static NameChangeAckPayload roundTrip(NameChangeAckPayload p) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        write(buf, p);
        byte[] bytes = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), bytes);
        return read(new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes)));
    }
}
