package bensvillagers;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Client -> server handshake sent on join: declares the client's MapPayload
 * wire format version ({@link MapPayload#FORMAT_VERSION}).
 *
 * <p>Purpose (2026-12-12): client/server jar skew previously disconnected
 * players with DecoderException on join (old server sent pre-versioning
 * payloads to a new client). Protection is now two-sided:
 * <ul>
 *   <li>New clients tolerant-decode legacy payloads (never disconnect).</li>
 *   <li>New servers WITHHOLD MapPayloads from players who never helloed
 *       (pre-handshake/old clients) instead of sending them a format they
 *       cannot decode — they degrade to "no map data", never a disconnect.</li>
 * </ul>
 */
public record ModHelloPayload(int formatVersion) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<ModHelloPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(BensVillagersMod.MOD_ID, "mod_hello"));

    public static final StreamCodec<FriendlyByteBuf, ModHelloPayload> CODEC = StreamCodec.of(
            (buf, value) -> buf.writeVarInt(value.formatVersion()),
            buf -> {
                try {
                    int v = buf.readableBytes() > 0 ? buf.readVarInt() : 0;
                    MapPayload.drainBuffer(buf);
                    return new ModHelloPayload(v);
                } catch (Throwable t) {
                    MapPayload.drainBuffer(buf);
                    return new ModHelloPayload(0);
                }
            }
    );

    @Override
    public CustomPacketPayload.Type<ModHelloPayload> type() {
        return TYPE;
    }

    /** Test helper: encode+decode round-trip. */
    public static ModHelloPayload roundTrip(ModHelloPayload p) {
        FriendlyByteBuf buf = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        CODEC.encode(buf, p);
        return CODEC.decode(buf);
    }
}
