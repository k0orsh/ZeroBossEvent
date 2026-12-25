package dev.zeroboss.zeroevent.command;

import com.mojang.brigadier.context.CommandContext;
import dev.zeroboss.zeroevent.config.ModConfig;
import dev.zeroboss.zeroevent.event.EventController;
import dev.zeroboss.zeroevent.util.Texts;
import me.lucko.fabric.api.permissions.v0.Permissions;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

public final class ZeroEventCommands {
	private ZeroEventCommands() {
	}

	public static void register() {
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
			ModConfig.General general = ModConfig.get().general;
			dispatcher.register(Commands.literal("zeroevent")
					.then(Commands.literal("start")
							.requires(Permissions.require(general.startPermission, general.startPermissionLevel))
							.executes(ZeroEventCommands::start))
					.then(Commands.literal("shock")
							.requires(Permissions.require(general.startPermission, general.startPermissionLevel))
							.executes(ZeroEventCommands::shock))
					.then(Commands.literal("cutscene")
							.requires(Permissions.require(general.startPermission, general.startPermissionLevel))
							.executes(ZeroEventCommands::cutscene))
					.then(Commands.literal("stop")
							.requires(Permissions.require(general.startPermission, general.startPermissionLevel))
							.executes(ZeroEventCommands::stop))
					.then(Commands.literal("reload")
							.requires(Permissions.require(general.startPermission, general.startPermissionLevel))
							.executes(ZeroEventCommands::reload))
					.then(Commands.literal("lockweapons")
							.requires(Permissions.require(general.startPermission, general.startPermissionLevel))
							.executes(ZeroEventCommands::lockWeapons))
					.then(Commands.literal("unlockweapons")
							.requires(Permissions.require(general.startPermission, general.startPermissionLevel))
							.executes(ZeroEventCommands::unlockWeapons)));
		});
	}

	private static int start(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		ServerPlayer player = source.getPlayer();
		reply(source, EventController.start(source.getServer(), player));
		return 1;
	}

	private static int shock(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		reply(source, EventController.shock(source.getServer()));
		return 1;
	}

	private static int cutscene(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		ServerPlayer player = source.getPlayer();
		reply(source, EventController.cutscene(source.getServer(), player));
		return 1;
	}

	private static int stop(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		reply(source, EventController.stop(source.getServer()));
		return 1;
	}

	private static int reload(CommandContext<CommandSourceStack> context) {
		ModConfig.load();
		reply(context.getSource(), ModConfig.get().messages.reloadReply);
		return 1;
	}

	private static int lockWeapons(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		reply(source, EventController.lockWeapons(source.getServer()));
		return 1;
	}

	private static int unlockWeapons(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		reply(source, EventController.unlockWeapons(source.getServer()));
		return 1;
	}

	private static void reply(CommandSourceStack source, String raw) {
		if (raw == null || raw.isBlank()) {
			return;
		}
		source.sendSuccess(() -> Texts.parse(raw), false);
	}
}
