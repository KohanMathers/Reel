package me.kmathers.reel.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record VideoPayload(Action action, String url) implements CustomPacketPayload {
    public enum Action {
        PLAY,
        STOP,
        OPEN
    }

    public static final CustomPacketPayload.Type<VideoPayload> TYPE = new CustomPacketPayload.Type<>(
            Identifier.fromNamespaceAndPath("reel-mod", "video"));
    public static final StreamCodec<FriendlyByteBuf, VideoPayload> CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeEnum(payload.action());
                buf.writeUtf(payload.url());
            },
            buf -> new VideoPayload(buf.readEnum(Action.class), buf.readUtf()));

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
