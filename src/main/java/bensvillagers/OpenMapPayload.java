package bensvillagers;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Server -> client packet telling the client to open the map overlay.
 * Sent from {@link TownMapBlock} when the block is right-clicked, so the map opens
 * in singleplayer AND on a dedicated server.
 *
 * <p>Carries the clicked block's position: the map's "current village" is anchored
 * to this block (requirement — scrolling/panning/syncs must never change which
 * village is shown), so the client pins the village containing/nearest this point.
 */
public record OpenMapPayload(int blockX, int blockY, int blockZ) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<OpenMapPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(BensVillagersMod.MOD_ID, "open_map"));

    public static final StreamCodec<FriendlyByteBuf, OpenMapPayload> CODEC = StreamCodec.of(
            (buf, value) -> {
                buf.writeInt(value.blockX());
                buf.writeInt(value.blockY());
                buf.writeInt(value.blockZ());
            },
            buf -> {
                try {
                    int x = buf.readableBytes() >= 4 ? buf.readInt() : 0;
                    int y = buf.readableBytes() >= 4 ? buf.readInt() : 0;
                    int z = buf.readableBytes() >= 4 ? buf.readInt() : 0;
                    MapPayload.drainBuffer(buf);
                    return new OpenMapPayload(x, y, z);
                } catch (Throwable t) {
                    MapPayload.drainBuffer(buf);
                    return new OpenMapPayload(0, 0, 0);
                }
            }
    );

    @Override
    public CustomPacketPayload.Type<OpenMapPayload> type() {
        return TYPE;
    }
}
