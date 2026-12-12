package bensvillagers;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.UUID;

/**
 * Client -> server packet: a custom name edit (village / villager / group).
 *
 * <p>The server persists the name in {@link VillageStore} and re-broadcasts the
 * updated {@link MapPayload} to every player with the map open, so renames sync
 * across all clients (previously names were client-local only).
 *
 * <p>{@code kind}: 1 = village (uses {@code id}), 2 = villager (uses {@code uuid}),
 * 3 = group/cluster (uses {@code key}). {@code name} empty clears the custom name.
 */
public record NameChangePayload(int kind, int id, UUID uuid, String key, String name)
        implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<NameChangePayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(BensVillagersMod.MOD_ID, "name_change"));

    public static final StreamCodec<FriendlyByteBuf, NameChangePayload> CODEC =
            StreamCodec.of(NameChangePayload::write, NameChangePayload::read);

    static NameChangePayload read(FriendlyByteBuf buf) {
        try {
            int kind = buf.readByte();
            int id = 0;
            UUID uuid = null;
            String key = "";
            if (kind == 1) id = buf.readInt();
            else if (kind == 2) uuid = buf.readUUID();
            else if (kind == 3) key = buf.readUtf(64);
            String name = buf.readUtf(64);
            MapPayload.drainBuffer(buf);
            return new NameChangePayload(kind, id, uuid, key, name);
        } catch (Throwable t) {
            MapPayload.drainBuffer(buf);
            return new NameChangePayload(0, 0, null, "", "");
        }
    }

    static void write(FriendlyByteBuf buf, NameChangePayload p) {
        buf.writeByte(p.kind());
        if (p.kind() == 1) buf.writeInt(p.id());
        else if (p.kind() == 2) buf.writeUUID(p.uuid());
        else if (p.kind() == 3) buf.writeUtf(p.key(), 64);
        buf.writeUtf(p.name(), 64);
    }

    @Override
    public CustomPacketPayload.Type<NameChangePayload> type() {
        return TYPE;
    }

    /** Round-trip through a FriendlyByteBuf (used by tests). */
    public static NameChangePayload roundTrip(NameChangePayload p) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        write(buf, p);
        byte[] bytes = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), bytes);
        return read(new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes)));
    }
}