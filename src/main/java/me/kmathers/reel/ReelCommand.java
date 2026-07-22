package me.kmathers.reel;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import me.kmathers.reel.network.VideoPayload;
import me.kmathers.reel.network.WorldScreenPayload;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

public final class ReelCommand {
    private ReelCommand() {
    }

    public static void register() {
        CommandRegistrationCallback.EVENT
                .register((dispatcher, registryAccess, environment) -> registerCommands(dispatcher));
    }

    private static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("reel")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("play")
                        .then(Commands.argument("url", StringArgumentType.string())
                                .executes(ReelCommand::playVideoBroadcast)
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(ReelCommand::playVideoForPlayer))
                                .then(Commands.argument("from", BlockPosArgument.blockPos())
                                        .then(Commands.argument("to", BlockPosArgument.blockPos())
                                                .executes(ReelCommand::playVideoWorldScreen)))))
                .then(Commands.literal("stop")
                        .executes(ReelCommand::stopVideo))
                .then(Commands.literal("open")
                        .executes(ReelCommand::openVideo)));
    }

    private static int playVideoBroadcast(CommandContext<CommandSourceStack> context) {
        String url = StringArgumentType.getString(context, "url");
        broadcast(context, new VideoPayload(VideoPayload.Action.PLAY, url));
        context.getSource().sendSuccess(() -> Reel.prefixed("Playing " + url + " for all players."), true);
        return 1;
    }

    private static int playVideoForPlayer(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        String url = StringArgumentType.getString(context, "url");
        ServerPlayer target = EntityArgument.getPlayer(context, "player");
        ServerPlayNetworking.send(target, new VideoPayload(VideoPayload.Action.PLAY, url));
        context.getSource().sendSuccess(
                () -> Reel.prefixed("Playing " + url + " for " + target.getName().getString() + "."), true);
        return 1;
    }

    private static int playVideoWorldScreen(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        String url = StringArgumentType.getString(context, "url");
        BlockPos posA = BlockPosArgument.getBlockPos(context, "from");
        BlockPos posB = BlockPosArgument.getBlockPos(context, "to");

        BlockPos min = new BlockPos(
                Math.min(posA.getX(), posB.getX()), Math.min(posA.getY(), posB.getY()),
                Math.min(posA.getZ(), posB.getZ()));
        BlockPos max = new BlockPos(
                Math.max(posA.getX(), posB.getX()), Math.max(posA.getY(), posB.getY()),
                Math.max(posA.getZ(), posB.getZ()));

        int sizeX = max.getX() - min.getX() + 1;
        int sizeY = max.getY() - min.getY() + 1;
        int sizeZ = max.getZ() - min.getZ() + 1;
        int thinAxes = (sizeX == 1 ? 1 : 0) + (sizeY == 1 ? 1 : 0) + (sizeZ == 1 ? 1 : 0);

        if (thinAxes == 0) {
            context.getSource().sendFailure(
                    Reel.prefixed(
                            "Screen must be exactly 1 block deep - this region is deeper than that on every axis."));
            return 0;
        }
        if (thinAxes > 1) {
            context.getSource().sendFailure(
                    Reel.prefixed("Screen region must be a flat rectangle, not a line or single block."));
            return 0;
        }

        ServerLevel level = context.getSource().getLevel();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int missingCount = 0;
        BlockPos firstMissing = null;
        for (int x = min.getX(); x <= max.getX(); x++) {
            for (int y = min.getY(); y <= max.getY(); y++) {
                for (int z = min.getZ(); z <= max.getZ(); z++) {
                    cursor.set(x, y, z);
                    if (level.getBlockState(cursor).isAir()) {
                        missingCount++;
                        if (firstMissing == null)
                            firstMissing = cursor.immutable();
                    }
                }
            }
        }
        if (missingCount > 0) {
            BlockPos reportPos = firstMissing;
            context.getSource().sendFailure(Reel.prefixed(
                    "Screen rectangle has " + missingCount + " missing block(s) - first gap at ("
                            + reportPos.getX() + ", " + reportPos.getY() + ", " + reportPos.getZ() + ")."));
            return 0;
        }

        broadcast(context, new WorldScreenPayload(url, min, max));
        context.getSource().sendSuccess(() -> Reel.prefixed("Playing " + url + " on the screen at ("
                + min.getX() + ", " + min.getY() + ", " + min.getZ() + ") to ("
                + max.getX() + ", " + max.getY() + ", " + max.getZ() + ")."), true);
        return 1;
    }

    private static int stopVideo(CommandContext<CommandSourceStack> context) {
        broadcast(context, new VideoPayload(VideoPayload.Action.STOP, ""));
        context.getSource().sendSuccess(() -> Reel.prefixed("Stopped playback for all players."), true);
        return 1;
    }

    private static int openVideo(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        ServerPlayNetworking.send(player, new VideoPayload(VideoPayload.Action.OPEN, ""));
        context.getSource().sendSuccess(() -> Reel.prefixed("Reopened the player."), true);
        return 1;
    }

    private static void broadcast(CommandContext<CommandSourceStack> context, CustomPacketPayload payload) {
        for (ServerPlayer player : context.getSource().getServer().getPlayerList().getPlayers()) {
            ServerPlayNetworking.send(player, payload);
        }
    }
}
