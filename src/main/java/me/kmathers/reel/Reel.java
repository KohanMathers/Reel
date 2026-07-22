package me.kmathers.reel;

import me.kmathers.reel.network.VideoPayload;
import me.kmathers.reel.network.WorldScreenPayload;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Reel implements ModInitializer {
    public static final String MOD_ID = "reel-mod";

    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.clientboundPlay().register(VideoPayload.TYPE, VideoPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(WorldScreenPayload.TYPE, WorldScreenPayload.CODEC);
        ReelCommand.register();
        LOGGER.info("Reel initialized");
    }

    public static MutableComponent prefixed(String message) {
        return Component.literal("[").withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD)
                .append(Component.literal("Reel").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD))
                .append(Component.literal("]").withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD))
                .append(Component.literal(" " + message).withStyle(ChatFormatting.WHITE));
    }
}