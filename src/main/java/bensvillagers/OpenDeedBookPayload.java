package bensvillagers;

import java.util.List;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server -> client: show these pages in the book screen. */
public record OpenDeedBookPayload(List<Component> pages) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<OpenDeedBookPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(BensVillagersMod.MOD_ID, "open_deed_book"));

    public static final StreamCodec<RegistryFriendlyByteBuf, OpenDeedBookPayload> CODEC =
            ComponentSerialization.STREAM_CODEC.apply(ByteBufCodecs.list())
                    .map(OpenDeedBookPayload::new, OpenDeedBookPayload::pages);

    @Override
    public CustomPacketPayload.Type<OpenDeedBookPayload> type() {
        return TYPE;
    }
}
