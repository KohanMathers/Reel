package me.kmathers.reel.client;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;

import me.kmathers.reel.Reel;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;

public final class ReelClientCommand {
    private ReelClientCommand() {
    }

    public static void register() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> registerCommands(dispatcher));
    }

    private static void registerCommands(CommandDispatcher<FabricClientCommandSource> dispatcher) {
        dispatcher.register(ClientCommands.literal("reel")
                .then(ClientCommands.literal("pause").executes(ReelClientCommand::pause))
                .then(ClientCommands.literal("resume").executes(ReelClientCommand::resume))
                .then(ClientCommands.literal("status").executes(ReelClientCommand::status))
                .then(ClientCommands.literal("volume")
                        .then(ClientCommands.argument("percent", IntegerArgumentType.integer(0, 100))
                                .executes(ReelClientCommand::volume))));
    }

    private static int pause(CommandContext<FabricClientCommandSource> context) {
        ReelClient.setPaused(true);
        context.getSource().sendFeedback(
                Reel.prefixed("Paused."));
        return 1;
    }

    private static int resume(CommandContext<FabricClientCommandSource> context) {
        ReelClient.setPaused(false);
        context.getSource().sendFeedback(Reel.prefixed("Resumed."));
        return 1;
    }

    private static int status(CommandContext<FabricClientCommandSource> context) {
        context.getSource().sendFeedback(Reel.prefixed(ReelClient.statusDescription()));
        return 1;
    }

    private static int volume(CommandContext<FabricClientCommandSource> context) {
        int percent = IntegerArgumentType.getInteger(context, "percent");
        ReelClient.setVolume(percent / 100.0f);
        context.getSource().sendFeedback(Reel.prefixed("Volume set to " + percent + "%."));
        return 1;
    }
}
