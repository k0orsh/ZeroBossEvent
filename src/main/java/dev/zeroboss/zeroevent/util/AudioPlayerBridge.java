package dev.zeroboss.zeroevent.util;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.CommandNode;
import dev.zeroboss.zeroevent.ZeroBossEvent;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Необязательная интеграция с AudioPlayer (henkelmax) + Simple Voice Chat через Brigadier.
 *
 * <p>В отличие от прежней версии, этот класс:</p>
 * <ul>
 *   <li>Проверяет реальное наличие подкоманды {@code /audioplayer play} в дереве команд;</li>
 *   <li>Выполняет {@code dispatcher.parse} + {@code dispatcher.execute} и проверяет код возврата
 *       и {@link CommandSyntaxException} вместо молчаливого {@code return true};</li>
 *   <li>Использует явные координаты камеры и пробует несколько совместимых вариантов синтаксиса
 *       и радиуса (глобальный {@code 999999}, настроенный {@code cutscene.audioDistance} и без радиуса),
 *       а при необходимости — контекст игрока ({@code withEntity});</li>
 *   <li>Пишет понятную диагностику в лог сервера ({@link ZeroBossEvent#LOGGER}), если трек не запустился.</li>
 * </ul>
 */
public final class AudioPlayerBridge {
	/** Максимальная слышимость трека: музыка слышна всем участникам на дальних кадрах кат-сцены. */
	private static final int MAX_RANGE = 999999;

	private static MinecraftServer activeServer;
	private static ServerLevel activeLevel;
	private static Vec3 activePos = Vec3.ZERO;
	private static String activeTrack;

	private AudioPlayerBridge() {
	}

	public static boolean modAvailable() {
		try {
			var loader = net.fabricmc.loader.api.FabricLoader.getInstance();
			return loader.isModLoaded("audioplayer") && loader.isModLoaded("voicechat");
		} catch (Throwable t) {
			return false;
		}
	}

	/** Проверяет, что моды загружены и команда {@code /audioplayer play} зарегистрирована. */
	public static boolean commandAvailable(MinecraftServer server) {
		if (server == null || !modAvailable()) {
			return false;
		}
		try {
			CommandNode<CommandSourceStack> root = server.getCommands().getDispatcher()
					.getRoot().getChild("audioplayer");
			if (root == null) {
				ZeroBossEvent.LOGGER.warn("AudioPlayer: команда /audioplayer не зарегистрирована на сервере");
				return false;
			}
			if (root.getChild("play") == null) {
				List<String> children = new ArrayList<>();
				for (CommandNode<CommandSourceStack> child : root.getChildren()) {
					children.add(child.getName());
				}
				ZeroBossEvent.LOGGER.warn(
						"AudioPlayer: подкоманда /audioplayer play отсутствует (доступные: {}). Используется musicSound.",
						children);
				logCommandUsage(server.getCommands().getDispatcher(), server.createCommandSourceStack()
						.withPermission(LevelBasedPermissionSet.OWNER));
				return false;
			}
			return true;
		} catch (Throwable t) {
			ZeroBossEvent.LOGGER.warn("AudioPlayer: ошибка проверки команды /audioplayer", t);
			return false;
		}
	}

	/** Оставлено для совместимости: трек находится по UUID/имени в момент запуска. */
	public static void prepare(MinecraftServer server, String track) {
	}

	/**
	 * Запускает трек AudioPlayer и возвращает {@code true} только если команда действительно
	 * успешно выполнилась (код возврата &gt; 0 без ошибок синтаксиса).
	 */
	public static boolean start(MinecraftServer server, ServerLevel level, Vec3 pos, String track,
			double distance, String category, Runnable fallback) {
		stop();
		if (track == null || track.isBlank()) {
			return false;
		}
		if (!modAvailable()) {
			ZeroBossEvent.LOGGER.warn("AudioPlayer: требуется наличие обоих модов (audioplayer и voicechat)");
			return false;
		}
		if (!commandAvailable(server)) {
			return false;
		}
		String key = track.trim();
		if (key.indexOf(' ') >= 0 || key.indexOf('\n') >= 0 || key.indexOf('\r') >= 0) {
			ZeroBossEvent.LOGGER.warn("AudioPlayer: некорректный audioTrack '{}' (содержит пробелы или переносы)", key);
			return false;
		}

		ServerLevel targetLevel = level != null ? level : server.overworld();
		Vec3 targetPos = pos != null ? pos : Vec3.ZERO;
		String coords = formatCoord(targetPos.x) + " " + formatCoord(targetPos.y) + " " + formatCoord(targetPos.z);
		int configuredRange = (int) Math.max(16L, Math.min(512L, Math.round(distance > 0.0 ? distance : 128.0)));
		ZeroBossEvent.LOGGER.info(
				"AudioPlayer: попытка запуска '{}' в {} на координатах ({}) с дальностью {}",
				key, targetLevel.dimension(), coords, configuredRange);

		List<String> candidates = new ArrayList<>();
		// 1. Безопасный радиус из конфига (работает от позиции игрока без превышения max_music_disc_range).
		candidates.add("audioplayer play " + key + " " + coords + " " + configuredRange);
		// 2. Стандартный предел AudioPlayer (256 блоков).
		if (configuredRange != 256) {
			candidates.add("audioplayer play " + key + " " + coords + " 256");
		}
		// 3. Без явного радиуса (используется радиус по умолчанию AudioPlayer).
		candidates.add("audioplayer play " + key + " " + coords);
		// 4. Глобальный радиус на случай, если max_music_disc_range увеличен вручную.
		candidates.add("audioplayer play " + key + " " + coords + " " + MAX_RANGE);

		// Контекст сервера, а при неудаче — с привязкой к первому игроку (на случай требований к источнику команды).
		CommandSourceStack serverSource = server.createCommandSourceStack()
				.withLevel(targetLevel)
				.withPosition(targetPos)
				.withPermission(LevelBasedPermissionSet.OWNER)
				.withSuppressedOutput();
		if (tryCandidates(server, serverSource, candidates, key, targetLevel, targetPos)) {
			return true;
		}

		ServerPlayer firstPlayer = server.getPlayerList().getPlayers().isEmpty()
				? null : server.getPlayerList().getPlayers().get(0);
		if (firstPlayer != null) {
			CommandSourceStack playerSource = serverSource.withEntity(firstPlayer);
			if (tryCandidates(server, playerSource, candidates, key, targetLevel, targetPos)) {
				return true;
			}
		}

		ZeroBossEvent.LOGGER.warn(
				"AudioPlayer: ни один вариант команды /audioplayer play для '{}' не сработал. Проверьте UUID трека, права и лимит max_music_disc_range в конфиге AudioPlayer.",
				key);
		logCommandUsage(server.getCommands().getDispatcher(), serverSource);
		return false;
	}

	private static void logCommandUsage(CommandDispatcher<CommandSourceStack> dispatcher, CommandSourceStack source) {
		try {
			CommandNode<CommandSourceStack> root = dispatcher.getRoot().getChild("audioplayer");
			if (root == null) {
				return;
			}
			Map<CommandNode<CommandSourceStack>, String> usage = dispatcher.getSmartUsage(root, source);
			ZeroBossEvent.LOGGER.info("AudioPlayer: зарегистрированный синтаксис /audioplayer: {}", usage.values());
		} catch (Throwable t) {
			ZeroBossEvent.LOGGER.debug("AudioPlayer: не удалось получить синтаксис команды: {}", t.toString());
		}
	}

	private static boolean tryCandidates(MinecraftServer server, CommandSourceStack source,
			List<String> candidates, String key, ServerLevel targetLevel, Vec3 targetPos) {
		CommandDispatcher<CommandSourceStack> dispatcher = server.getCommands().getDispatcher();
		for (String command : candidates) {
			int result = executeChecked(dispatcher, source, command);
			if (result > 0) {
				activeServer = server;
				activeLevel = targetLevel;
				activePos = targetPos;
				activeTrack = key;
				ZeroBossEvent.LOGGER.info("AudioPlayer: трек запущен командой '/{}' (result={})", command, result);
				return true;
			}
		}
		return false;
	}

	/**
	 * Перезапускает трек в новой позиции, если активный источник звука отстал сильнее, чем на {@code maxDist}.
	 */
	public static void restartIfFar(MinecraftServer server, ServerLevel level, Vec3 pos,
			String track, double distance, String category, double maxDist) {
		if (pos == null || track == null || track.isBlank() || activeTrack == null) {
			return;
		}
		if (activeLevel == level && activePos.distanceToSqr(pos) <= maxDist * maxDist) {
			return;
		}
		start(server, level, pos, track, distance, category, null);
	}

	/** Останавливает текущий трек командой {@code /audioplayer stop} и сбрасывает состояние. */
	public static void stop() {
		MinecraftServer server = activeServer;
		ServerLevel level = activeLevel;
		Vec3 pos = activePos;
		String track = activeTrack;
		activeServer = null;
		activeLevel = null;
		activePos = Vec3.ZERO;
		activeTrack = null;
		if (server == null || track == null || track.isBlank() || !modAvailable()) {
			return;
		}
		CommandDispatcher<CommandSourceStack> dispatcher = server.getCommands().getDispatcher();
		CommandSourceStack source = server.createCommandSourceStack()
				.withLevel(level != null ? level : server.overworld())
				.withPosition(pos != null ? pos : Vec3.ZERO)
				.withPermission(LevelBasedPermissionSet.OWNER)
				.withSuppressedOutput();
		if (executeChecked(dispatcher, source, "audioplayer stop " + track) <= 0) {
			ZeroBossEvent.LOGGER.warn("AudioPlayer: не удалось остановить трек '{}' командой /audioplayer stop", track);
		}
	}

	private static int executeChecked(CommandDispatcher<CommandSourceStack> dispatcher,
			CommandSourceStack source, String command) {
		try {
			ParseResults<CommandSourceStack> parsed = dispatcher.parse(command, source);
			if (parsed.getReader().canRead()) {
				ZeroBossEvent.LOGGER.debug("AudioPlayer: лишние аргументы в '/{}' начиная с '{}'",
						command, parsed.getReader().getRemaining());
				return 0;
			}
			if (!parsed.getExceptions().isEmpty()) {
				ZeroBossEvent.LOGGER.debug("AudioPlayer: ошибка разбора '/{}': {}",
						command, parsed.getExceptions().values().iterator().next().getMessage());
				return 0;
			}
			int result = dispatcher.execute(parsed);
			if (result <= 0) {
				ZeroBossEvent.LOGGER.warn("AudioPlayer: команда '/{}' вернула {}", command, result);
			}
			return result;
		} catch (CommandSyntaxException e) {
			ZeroBossEvent.LOGGER.warn("AudioPlayer: команда '/{}' отклонена: {}", command, e.getMessage());
			return 0;
		} catch (Throwable t) {
			ZeroBossEvent.LOGGER.warn("AudioPlayer: сбой выполнения '/{}': {}", command, t.toString());
			return 0;
		}
	}

	private static String formatCoord(double value) {
		return String.format(Locale.ROOT, "%.2f", value);
	}
}
