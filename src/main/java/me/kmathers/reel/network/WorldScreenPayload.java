package me.kmathers.reel.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record WorldScreenPayload(String url, BlockPos from, BlockPos to) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<WorldScreenPayload> TYPE = new CustomPacketPayload.Type<>(
            Identifier.fromNamespaceAndPath("reel-mod", "world_screen"));
    public static final StreamCodec<FriendlyByteBuf, WorldScreenPayload> CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeUtf(payload.url());
                buf.writeBlockPos(payload.from());
                buf.writeBlockPos(payload.to());
            },
            buf -> new WorldScreenPayload(buf.readUtf(), buf.readBlockPos(), buf.readBlockPos()));

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
