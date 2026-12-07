package minecraftworldmap;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Server -> client packet telling the client to open the map overlay.
 * Sent from {@link TownMapBlock} when the block is right-clicked, so the map opens
 * in singleplayer AND on a dedicated server.
 */
public record OpenMapPayload() implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<OpenMapPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(MinecraftWorldMapMod.MOD_ID, "open_map"));

    public static final StreamCodec<FriendlyByteBuf, OpenMapPayload> CODEC =
            StreamCodec.of((buf, value) -> {}, buf -> new OpenMapPayload());

    @Override
    public CustomPacketPayload.Type<OpenMapPayload> type() {
        return TYPE;
    }
}
