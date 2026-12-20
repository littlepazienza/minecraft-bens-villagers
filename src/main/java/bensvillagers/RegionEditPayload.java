package bensvillagers;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.UUID;

/**
 * Client -> server packet: edit a region (rename, recenter, or resize).
 *
 * <p>All three editable fields (name, center, radius) are always sent together;
 * the server applies whichever fields changed to the matching region. The
 * server replies with a {@link RegionEditAckPayload} so the client knows the
 * edit actually landed.
 *
 * <p>{@code kind} is informational for logging: 1 = rename, 2 = recenter,
 * 3 = resize, 4 = full edit, 5 = delete, 6 = add/create.
 */
public record RegionEditPayload(UUID id, int kind, String name, double centerX, double centerZ, double radius)
        implements CustomPacketPayload {
    static final int RENAME = 1, MOVE = 2, DELETE = 5, CREATE = 6;

    public static final CustomPacketPayload.Type<RegionEditPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(BensVillagersMod.MOD_ID, "region_edit"));

    public static final StreamCodec<FriendlyByteBuf, RegionEditPayload> CODEC =
            StreamCodec.of(RegionEditPayload::write, RegionEditPayload::read);

    static RegionEditPayload read(FriendlyByteBuf buf) {
        try {
            UUID id = buf.readUUID();
            int kind = buf.readByte();
            String name = buf.readUtf(64);
            double cx = buf.readDouble();
            double cz = buf.readDouble();
            double radius = buf.readDouble();
            MapPayload.drainBuffer(buf);
            return new RegionEditPayload(id, kind, name, cx, cz, radius);
        } catch (Throwable t) {
            MapPayload.drainBuffer(buf);
            return new RegionEditPayload(new UUID(0, 0), 0, "", 0, 0, RegionRecord.DEFAULT_RADIUS);
        }
    }

    static void write(FriendlyByteBuf buf, RegionEditPayload p) {
        buf.writeUUID(p.id());
        buf.writeByte(p.kind());
        buf.writeUtf(p.name() == null ? "" : p.name(), 64);
        buf.writeDouble(p.centerX());
        buf.writeDouble(p.centerZ());
        buf.writeDouble(p.radius());
    }

    @Override
    public CustomPacketPayload.Type<RegionEditPayload> type() {
        return TYPE;
    }

    public static RegionEditPayload roundTrip(RegionEditPayload p) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        write(buf, p);
        byte[] bytes = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), bytes);
        return read(new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes)));
    }
}
