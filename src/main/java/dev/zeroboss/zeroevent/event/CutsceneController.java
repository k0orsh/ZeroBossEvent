package dev.zeroboss.zeroevent.event;

import dev.zeroboss.zeroevent.config.ModConfig;
import dev.zeroboss.zeroevent.util.AudioPlayerBridge;
import dev.zeroboss.zeroevent.util.Fx;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundSetCameraPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.Team;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Кат-сцена финала: управление камерой и наблюдателями, предзагрузка чанков
 * со скользящим окном, главы/драматургия и переходы между кадрами.
 *
 * <p>Режим камеры задаётся параметром {@code cutscene.useCameraEntity}:</p>
 * <ul>
 *   <li><strong>{@code true} (по умолчанию, рекомендуется):</strong> невидимая сущность
 *       {@link Display.BlockDisplay} + {@link ClientboundSetCameraPacket} с клиентской
 *       интерполяцией ({@code cameraInterpolationTicks}). Убраны ежетиковые телепорты
 *       игроков и дублирующие пакеты позиции — плавная картинка 60–240 FPS без микрофризов.
 *       При {@code /kill @e[type=!player]} маркер автоматически пересоздаётся на следующем тике.</li>
 *   <li><strong>{@code false}:</strong> прямое позиционирование спектаторов с точными
 *       {@code x, y, z, yaw, pitch} (20 Гц, запасной режим).</li>
 * </ul>
 */
final class CutsceneController {
	/** Тег сущности-камеры: используется для очистки «осиротевших» камер после падения сервера. */
	static final String CAMERA_TAG = "zbe_cutscene_camera";

	/** Максимальная длительность кат-сцены 0 (наблюдение за последним живым), в тиках. */
	private static final double LAST_STAND_RAMP_TICKS = 180.0;
	/** Дистанция, при превышении которой в режиме сущности-камеры маркер пересоздаётся. */
	private static final double CAMERA_RECREATE_DIST_SQ = 64.0 * 64.0;
	/** Дистанция, при превышении которой тело спектатора плавно подтягивается к камере (без ежетикового tp). */
	private static final double PLAYER_RECENTER_DIST_SQ = 24.0 * 24.0;

	/** Исходное значение SPECTATORS_GENERATE_CHUNKS по каждому затронутому измерению. */
	private static final Map<ResourceKey<Level>, Boolean> SAVED_SPECTATOR_CHUNK_RULES = new HashMap<>();

	// --- Кат-сцена 0: наблюдение за последним живым игроком ---
	static boolean lastStandActive;
	static long lastStandTick;
	static UUID lastStandTargetId;

	// --- Драматургия финала ---
	private static final int CUTSCENE_PULSE_TOTAL = 30;
	private static final boolean[] CUTSCENE_CHAPTERS_SHOWN = new boolean[4];
	private static Vec3 cutsceneFocus = Vec3.ZERO;
	private static int cutscenePulseTicks;
	private static int cutsceneBellCooldown;

	// --- Камера ---
	private static Vec3 cutsceneCameraPos = Vec3.ZERO;
	private static float cutsceneCameraYaw;
	private static float cutsceneCameraPitch;
	/** Тик камеры: обновляется каждый серверный тик, независимо от tickIntervalTicks. */
	private static long cutsceneCameraTick;
	/** Индекс кадра, для которого уже обновлялся фокус камеры. */
	private static int lastCameraShotIndex = -1;
	/** Индекс кадра, для которого в последний раз синхронизировалась камера. */
	private static int lastSyncedShotIndex = -1;
	private static Display.BlockDisplay cameraEntity;
	private static int lastCameraInterpolationTicks = -1;
	/** Тик сервера, когда текущая сущность-камера была заспавнена (нужно подождать 1 тик до AddEntity). */
	private static long cameraSpawnedTick = -1L;
	private static float lastSentCameraYaw;
	private static boolean hasLastSentCameraYaw;
	private static final Map<UUID, Long> LAST_PLAYER_CHUNK = new HashMap<>();
	/** Тик сервера, с которого игроку безопасно отправлять ClientboundSetCameraPacket. */
	private static final Map<UUID, Long> PLAYER_ATTACH_READY_TICK = new HashMap<>();
	/** Игроки, которым нужно ещё пару тиков повторить пакет камеры после привязки/пересоздания. */
	private static final Map<UUID, Long> CAMERA_RESYNC_UNTIL = new HashMap<>();
	/** Чанки, уже переведённые в snowy_plains за текущую кат-сцену. */
	private static final Set<Long> SNOWED_BIOME_CHUNKS = new HashSet<>();
	private static final int MAX_SNOW_BIOME_CHUNKS_PER_TICK = 4;
	private static ServerLevel cachedSnowBiomeLevel;
	private static Holder<Biome> cachedSnowBiome;

	// --- Предзагрузка чанков (скользящее окно по кадрам) ---
	private record PreloadTicket(ServerLevel level, ChunkPos pos, int shotIndex) {
	}

	private record PreloadRequest(int shotIndex, ChunkPos pos) {
	}

	private static final List<PreloadTicket> CUTSCENE_PRELOAD_TICKETS = new ArrayList<>();
	private static final Set<Long> CUTSCENE_PRELOAD_TICKET_KEYS = new HashSet<>();
	private static final List<PreloadRequest> CUTSCENE_PRELOAD_PLAN = new ArrayList<>();
	private static int cutscenePreloadCursor;
	private static boolean cutscenePreloadPlanBuilt;

	/** Активный кадр (план) кат-сцены в момент tick. */
	record ShotFrame(int index, ModConfig.Shot shot, long elapsed, long span) {
		double progress() {
			long denom = Math.max(1L, span);
			return Math.max(0.0, Math.min(1.0, elapsed / (double) denom));
		}
	}

	private CutsceneController() {
	}

	// ------------------------------------------------------------------
	// Запуск, тик и остановка
	// ------------------------------------------------------------------

	static void start(MinecraftServer server, ModConfig config) {
		stopCamera(server);
		EventController.phase = EventController.Phase.CUTSCENE;
		EventController.phaseTick = 0L;
		cutsceneCameraTick = 0L;
		ModConfig.Cutscene settings = config.cutscene;
		EventController.hideBar();
		cutsceneFocus = EventController.lastFallenPos.equals(Vec3.ZERO)
				? EventController.origin : EventController.lastFallenPos;
		for (int i = 0; i < CUTSCENE_CHAPTERS_SHOWN.length; i++) {
			CUTSCENE_CHAPTERS_SHOWN[i] = false;
		}
		cutscenePulseTicks = 0;
		cutsceneBellCooldown = 30;
		cutsceneCameraPos = Vec3.ZERO;
		cutsceneCameraYaw = 0.0f;
		cutsceneCameraPitch = 0.0f;
		lastCameraShotIndex = -1;
		lastSyncedShotIndex = -1;
		lastCameraInterpolationTicks = -1;
		cameraSpawnedTick = -1L;
		hasLastSentCameraYaw = false;
		LAST_PLAYER_CHUNK.clear();
		PLAYER_ATTACH_READY_TICK.clear();
		SNOWED_BIOME_CHUNKS.clear();
		cachedSnowBiomeLevel = null;
		cachedSnowBiome = null;
		lastStandActive = false;
		lastStandTargetId = null;
		lastStandTick = 0L;
		EventController.clearAbilitiesForCutscene();
		ServerLevel level = EventController.eventLevel != null ? EventController.eventLevel : server.overworld();
		forceSpectatorChunks(server, level);
		EventController.FREEZE_ANCHOR.clear();
		EventController.DOOMED.clear();
		EventController.SHOCKED.clear();
		LightOrbManager.clear(server);
		FreezeVisuals.clearFreezeVisuals(server);
		CutsceneFreeze.reset();
		if (hasShots(settings)) {
			ShotFrame first = shotAt(settings, 0L);
			if (first != null) {
				ModConfig.Shot shot = first.shot();
				setCameraState(shot.x, shot.y, shot.z, (float) shot.yaw, clampPitch((float) shot.pitch));
				refreshShotFocus(level, first.index(), shot.x, shot.y, shot.z);
				lastSyncedShotIndex = first.index();
				tickCutscenePreload(level, settings, first.index());
			}
		}
		for (UUID id : EventController.PARTICIPANTS) {
			ServerPlayer player = server.getPlayerList().getPlayer(id);
			if (player == null) {
				continue;
			}
			if (!player.isAlive() || player.isDeadOrDying()) {
				EventController.PENDING_RESPAWN.add(id);
			} else if (!player.isSpectator()) {
				player.setGameMode(GameType.SPECTATOR);
			}
		}
		hideCutsceneSpectators(server);
		if (!hasShots(settings)) {
			updateWaypointCameraState(settings, 0L);
		}
		if (settings.moveSpectators) {
			syncSpectators(server, level, settings,
					cutsceneCameraPos.x, cutsceneCameraPos.y, cutsceneCameraPos.z,
					cutsceneCameraYaw, cutsceneCameraPitch, true);
		}
		refreshPlayerTracking(server);
		if (settings.enabled) {
			EventController.broadcast(server, settings.startMessage);
			boolean audioStarted = false;
			if (settings.audioPlayerEnabled && !settings.audioTrack.isBlank()) {
				Vec3 audioOrigin = resolveAudioOrigin(server, level, settings);
				audioStarted = AudioPlayerBridge.start(server, level, audioOrigin, settings.audioTrack,
						settings.audioDistance, settings.audioCategory,
						() -> playFallbackMusic(server, settings));
			}
			if (!audioStarted && !settings.musicSound.isBlank()) {
				playFallbackMusic(server, settings);
			}
			if (settings.dramatic && !level.players().isEmpty()) {
				Vec3 audio = cutsceneAudioCenter(settings);
				Vec3 at = hasShots(settings) ? cutsceneFocus.add(0.0, 1.0, 0.0) : audio;
				Fx.sound(level, audio, SoundEvents.WARDEN_HEARTBEAT, SoundSource.AMBIENT, 1.6f, 0.65f);
				Fx.particles(level, at, ParticleTypes.SNOWFLAKE, 40, 1.5, 0.05);
				Fx.particles(level, cutsceneFocus.add(0.0, 0.25, 0.0), ParticleTypes.WHITE_ASH, 30, 1.2, 0.04);
				Fx.ring(level, cutsceneFocus.add(0.0, 0.2, 0.0), 2.4, 28, ParticleTypes.SNOWFLAKE, 0.04);
			}
		}
	}

	private static void playFallbackMusic(MinecraftServer server, ModConfig.Cutscene settings) {
		if (settings.musicSound.isBlank()) {
			return;
		}
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (player.level() instanceof ServerLevel playerLevel) {
				Fx.sound(playerLevel, player.position(), Fx.sound(settings.musicSound, null),
						SoundSource.MUSIC, settings.musicVolume, settings.musicPitch);
			}
		}
	}

	/** Логика кат-сцены (главы, драматургия, заморозка). Вызывается с учётом tickIntervalTicks. */
	static void tick(MinecraftServer server, ModConfig config, long delta) {
		EventController.phaseTick = cutsceneCameraTick;
		ModConfig.Cutscene settings = config.cutscene;
		if (!settings.enabled) {
			EventController.finish(server, config);
			return;
		}
		ServerLevel level = EventController.eventLevel != null ? EventController.eventLevel : server.overworld();
		long duration = cutsceneDurationTicks(settings);
		if (settings.showChapterTitles) {
			tickCutsceneChapters(server, level, settings, duration);
		}
		if (settings.dramatic) {
			tickCutsceneDrama(level, settings, duration);
		}
		if (hasShots(settings)) {
			CutsceneFreeze.tickShotFreeze(level, settings, shotAt(settings, EventController.phaseTick));
		} else if (settings.freezeWorld && server.getTickCount() % settings.freezeIntervalTicks == 0L) {
			CutsceneFreeze.freezeWorld(server, settings, duration, EventController.phaseTick);
		}
		if (EventController.phaseTick >= duration) {
			EventController.finish(server, config);
		}
	}

	/** Камера и наблюдатели обновляются каждый серверный тик. */
	static void tickCamera(MinecraftServer server, ModConfig config) {
		if (!config.cutscene.enabled) {
			return;
		}
		ModConfig.Cutscene settings = config.cutscene;
		ServerLevel level = EventController.eventLevel != null ? EventController.eventLevel : server.overworld();
		cutsceneCameraTick++;
		boolean shotChanged = false;
		if (hasShots(settings)) {
			ShotFrame frame = shotAt(settings, cutsceneCameraTick);
			if (frame != null) {
				int idx = frame.index();
				shotChanged = idx != lastSyncedShotIndex;
				lastSyncedShotIndex = idx;
				if (shotChanged) {
					evictOldPreloadTickets(idx);
				}
				tickCutscenePreload(level, settings, idx);
				updateShotCameraState(level, frame);
			}
		} else {
			updateWaypointCameraState(settings, cutsceneCameraTick);
		}
		if (settings.moveSpectators) {
			syncSpectators(server, level, settings,
					cutsceneCameraPos.x, cutsceneCameraPos.y, cutsceneCameraPos.z,
					cutsceneCameraYaw, cutsceneCameraPitch, shotChanged);
		}
		if (settings.snowBiomeEnabled) {
			applySnowBiomeAroundViewers(server, level, settings);
		}
		if (shotChanged && settings.audioPlayerEnabled && settings.audioPlayerRestartOnFarJump
				&& !settings.audioTrack.isBlank()) {
			AudioPlayerBridge.restartIfFar(server, level, resolveAudioOrigin(server, level, settings),
					settings.audioTrack, settings.audioDistance, settings.audioCategory, 256.0);
		}
	}

	// ------------------------------------------------------------------
	// Камера и наблюдатели
	// ------------------------------------------------------------------

	private static void discardCameraEntity() {
		CAMERA_RESYNC_UNTIL.clear();
		PLAYER_ATTACH_READY_TICK.clear();
		cameraSpawnedTick = -1L;
		hasLastSentCameraYaw = false;
		lastCameraInterpolationTicks = -1;
		if (cameraEntity != null) {
			if (!cameraEntity.isRemoved()) {
				cameraEntity.discard();
			}
			cameraEntity = null;
		}
	}

	/**
	 * Гарантирует существование валидной сущности-камеры в нужном измерении.
	 * @return {@code true}, если сущность была только что создана/пересоздана.
	 */
	private static boolean ensureCameraEntity(ServerLevel level, ModConfig.Cutscene settings,
			double x, double y, double z, float yaw, float pitch, boolean forceRecreate) {
		if (cameraEntity != null) {
			boolean invalid = cameraEntity.isRemoved() || cameraEntity.level() != level;
			boolean jumpedFar = forceRecreate
					|| cameraEntity.position().distanceToSqr(x, y, z) > CAMERA_RECREATE_DIST_SQ;
			if (invalid || jumpedFar) {
				discardCameraEntity();
			}
		}
		int interpTicks = Math.max(1, Math.min(20, settings.cameraInterpolationTicks));
		if (cameraEntity != null) {
			if (lastCameraInterpolationTicks != interpTicks) {
				cameraEntity.setPosRotInterpolationDuration(interpTicks);
				lastCameraInterpolationTicks = interpTicks;
			}
			return false;
		}
		Display.BlockDisplay cam = new Display.BlockDisplay(EntityType.BLOCK_DISPLAY, level);
		cam.setBlockState(Blocks.AIR.defaultBlockState());
		cam.setNoGravity(true);
		cam.setInvulnerable(true);
		cam.setSilent(true);
		cam.noPhysics = true;
		cam.setRequiresPrecisePosition(true);
		cam.setPosRotInterpolationDuration(interpTicks);
		cam.snapTo(x, y, z, yaw, pitch);
		cam.setYHeadRot(yaw);
		cam.addTag(CAMERA_TAG);
		if (!level.addFreshEntity(cam)) {
			return false;
		}
		cameraEntity = cam;
		lastCameraInterpolationTicks = interpTicks;
		cameraSpawnedTick = level.getServer() != null ? level.getServer().getTickCount() : -1L;
		hasLastSentCameraYaw = true;
		lastSentCameraYaw = yaw;
		return true;
	}

	/**
	 * Обновляет координаты и поворот маркера камеры без вызова {@code ChunkSource#move(Entity)}
	 * (в 1.21.11 этот метод принимает только {@link ServerPlayer}).
	 * Отправка {@link ClientboundEntityPositionSyncPacket} выполняется напрямую всем
	 * привязанным спектаторам каждый тик в {@link #syncSpectators}, поэтому {@code needsSync}
	 * не взводится во избежание дублирующего конфликтующего пакета от {@code ServerEntity}.
	 *
	 * @return {@code true}, если маркер был пересоздан и нужна повторная привязка спектаторов.
	 */
	private static boolean updateCameraEntity(ServerLevel level, ModConfig.Cutscene settings,
			double x, double y, double z, float yaw, float pitch, boolean shotChanged) {
		boolean recreated = ensureCameraEntity(level, settings, x, y, z, yaw, pitch, shotChanged);
		if (cameraEntity == null || cameraEntity.isRemoved() || cameraEntity.level() != level) {
			return false;
		}
		cameraEntity.setPos(x, y, z);
		cameraEntity.setYRot(yaw);
		cameraEntity.setXRot(pitch);
		cameraEntity.setYHeadRot(yaw);
		return recreated;
	}

	/**
	 * Единая синхронизация всех наблюдателей с позицией и поворотом камеры.
	 * В режиме {@code useCameraEntity = true} исключены ежетиковые телепорты игроков и
	 * дублирующие пакеты позиции/камеры — движение интерполируется клиентом на полном FPS.
	 */
	private static void syncSpectators(MinecraftServer server, ServerLevel level,
			ModConfig.Cutscene settings, double x, double y, double z,
			float yaw, float pitch, boolean shotChanged) {
		forceSpectatorChunks(server, level);
		Vec3 target = new Vec3(x, y, z);
		long chunkKey = ChunkPos.asLong(((int) Math.floor(x)) >> 4, ((int) Math.floor(z)) >> 4);

		if (settings.useCameraEntity) {
			boolean recreated = updateCameraEntity(level, settings, x, y, z, yaw, pitch, shotChanged);
			if (cameraEntity == null || cameraEntity.isRemoved()) {
				return;
			}
			// Выравниваем угол yaw, чтобы при переходе через -180° / +180° камера не крутилась назад.
			float smoothYaw = hasLastSentCameraYaw ? unwrapYaw(lastSentCameraYaw, yaw) : yaw;
			lastSentCameraYaw = smoothYaw;
			hasLastSentCameraYaw = true;
			cameraEntity.setYRot(smoothYaw);
			cameraEntity.setYHeadRot(smoothYaw);

			// При смене кадра ставим тело спектатора в середину траектории кадра, чтобы
			// во время всего пролёта вообще не приходилось слать мид-шот teleport-пакеты.
			Vec3 anchorPos = target;
			if (shotChanged && hasShots(settings)) {
				ShotFrame frame = shotAt(settings, cutsceneCameraTick);
				if (frame != null) {
					ModConfig.Shot shot = frame.shot();
					Vec3 mid = new Vec3(shot.x + shot.dx * 0.5, shot.y + shot.dy * 0.5, shot.z + shot.dz * 0.5);
					if (mid.distanceToSqr(target) <= 20.0 * 20.0) {
						anchorPos = mid;
					}
				}
			}

			long serverTick = server.getTickCount();
			// Каждый тик отправляем точный абсолютный sync-пакет всем привязанным зрителям:
			// клиент плавно интерполирует и позицию, и поворот на полном FPS на каждом кадре,
			// включая чисто вертикальные кадры (dx=0, dz=0) и медленные разгоны smootherstep.
			ClientboundEntityPositionSyncPacket syncPacket = new ClientboundEntityPositionSyncPacket(
					cameraEntity.getId(),
					new PositionMoveRotation(target, Vec3.ZERO, smoothYaw, pitch),
					false);
			for (UUID id : EventController.PARTICIPANTS) {
				ServerPlayer player = server.getPlayerList().getPlayer(id);
				if (player == null || !player.isSpectator()) {
					continue;
				}
				boolean levelChanged = player.level() != level;
				boolean needsRecenter = recreated || shotChanged || levelChanged
						|| player.position().distanceToSqr(target) > PLAYER_RECENTER_DIST_SQ;

				if (needsRecenter) {
					// На тике пересоздания/смены кадра ставим зрителя в anchorPos (или в target при
					// изменении измерения) и ждём 1–2 тика, пока ChunkMap отправит AddEntityPacket камеры.
					boolean farJump = player.position().distanceToSqr(target) > 512.0 * 512.0;
					long settleTicks = (levelChanged || farJump) ? 2L : 1L;
					Vec3 tpPos = (recreated || levelChanged) ? target : anchorPos;
					moveSpectatorBody(level, player, tpPos, smoothYaw, pitch, chunkKey, true);
					PLAYER_ATTACH_READY_TICK.put(id, serverTick + settleTicks);
					CAMERA_RESYNC_UNTIL.remove(id);
					continue;
				}

				player.setDeltaMovement(Vec3.ZERO);
				player.setYRot(smoothYaw);
				player.setXRot(pitch);
				player.setYHeadRot(smoothYaw);

				long readyTick = Math.max(cameraSpawnedTick + 1L,
						PLAYER_ATTACH_READY_TICK.getOrDefault(id, 0L));
				if (serverTick < readyTick) {
					// Камера только что создана или игрок ещё завершает телепорт/смену измерения:
					// держим игрока на точной позиции кадра, не привязывая к несуществующей на клиенте сущности.
					if (player.connection != null) {
						player.connection.teleport(
								new PositionMoveRotation(target, Vec3.ZERO, smoothYaw, pitch), Set.of());
					}
					continue;
				}

				boolean needsAttach = player.getCamera() != cameraEntity;
				if (needsAttach) {
					player.setCamera(cameraEntity);
					CAMERA_RESYNC_UNTIL.put(id, serverTick + 3L);
					if (player.connection != null) {
						player.connection.send(syncPacket);
						player.connection.send(new ClientboundSetCameraPacket(cameraEntity));
					}
					continue;
				}

				if (player.connection != null) {
					player.connection.send(syncPacket);
					Long resyncUntil = CAMERA_RESYNC_UNTIL.get(id);
					if (resyncUntil != null) {
						if (serverTick <= resyncUntil) {
							player.connection.send(new ClientboundSetCameraPacket(cameraEntity));
						} else {
							CAMERA_RESYNC_UNTIL.remove(id);
						}
					}
				}
			}
			return;
		}

		// Прямой режим без маркер-сущности: гарантированное движение камеры и поворота.
		if (cameraEntity != null) {
			detachAndDiscardCamera(server);
		}
		for (UUID id : EventController.PARTICIPANTS) {
			ServerPlayer player = server.getPlayerList().getPlayer(id);
			if (player == null || !player.isSpectator()) {
				continue;
			}
			if (player.getCamera() != player) {
				player.setCamera(player);
			}
			player.setDeltaMovement(Vec3.ZERO);
			player.setYRot(yaw);
			player.setXRot(pitch);
			player.setYHeadRot(yaw);
			moveSpectatorBody(level, player, target, yaw, pitch, chunkKey, shotChanged);
		}
	}

	/**
	 * Переносит тело спектатора в точку камеры и обновляет трекинг чанков только при
	 * смене измерения, смене кадра или пересечении границы чанка.
	 */
	private static boolean moveSpectatorBody(ServerLevel level, ServerPlayer player,
			Vec3 target, float yaw, float pitch, long chunkKey, boolean forceChunkMove) {
		UUID id = player.getUUID();
		if (player.level() != level) {
			player.teleportTo(level, target.x, target.y, target.z, Set.of(), yaw, pitch, false);
			level.getChunkSource().move(player);
			LAST_PLAYER_CHUNK.put(id, chunkKey);
			return true;
		}
		if (player.connection != null) {
			player.connection.teleport(
					new PositionMoveRotation(target, Vec3.ZERO, yaw, pitch), Set.of());
		}
		Long prev = LAST_PLAYER_CHUNK.put(id, chunkKey);
		if (forceChunkMove || prev == null || prev.longValue() != chunkKey) {
			level.getChunkSource().move(player);
			return true;
		}
		return false;
	}

	private static void detachAndDiscardCamera(MinecraftServer server) {
		if (cameraEntity != null && server != null) {
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				if (player.getCamera() == cameraEntity) {
					player.setCamera(player);
				}
			}
		}
		discardCameraEntity();
	}

	/**
	 * Временно включает ванильное правило SPECTATORS_GENERATE_CHUNKS для каждого
	 * измерения, в котором оказываются спектаторы (включая Незер/Энд в кат-сцене 0).
	 */
	private static void forceSpectatorChunks(MinecraftServer server, ServerLevel level) {
		if (server == null || level == null) {
			return;
		}
		ResourceKey<Level> key = level.dimension();
		if (SAVED_SPECTATOR_CHUNK_RULES.containsKey(key)) {
			return;
		}
		boolean current = Boolean.TRUE.equals(level.getGameRules().get(GameRules.SPECTATORS_GENERATE_CHUNKS));
		SAVED_SPECTATOR_CHUNK_RULES.put(key, current);
		if (!current) {
			level.getGameRules().set(GameRules.SPECTATORS_GENERATE_CHUNKS, true, server);
		}
	}

	private static void restoreSpectatorChunks(MinecraftServer server) {
		if (SAVED_SPECTATOR_CHUNK_RULES.isEmpty()) {
			return;
		}
		if (server != null) {
			for (Map.Entry<ResourceKey<Level>, Boolean> entry : SAVED_SPECTATOR_CHUNK_RULES.entrySet()) {
				if (Boolean.FALSE.equals(entry.getValue())) {
					ServerLevel level = server.getLevel(entry.getKey());
					if (level != null) {
						level.getGameRules().set(GameRules.SPECTATORS_GENERATE_CHUNKS, false, server);
					}
				}
			}
		}
		SAVED_SPECTATOR_CHUNK_RULES.clear();
	}

	/** Снимает камеру-сущность со всех игроков, удаляет её и возвращает игровые правила. */
	static void stopCamera(MinecraftServer server) {
		detachAndDiscardCamera(server);
		LAST_PLAYER_CHUNK.clear();
		PLAYER_ATTACH_READY_TICK.clear();
		SNOWED_BIOME_CHUNKS.clear();
		cachedSnowBiomeLevel = null;
		cachedSnowBiome = null;
		restoreSpectatorChunks(server);
	}

	/** Безопасно готовит вернувшегося или поздно зашедшего игрока (включая 2-го игрока) к кат-сцене. */
	static void prepareLateSpectator(MinecraftServer server, ServerPlayer player) {
		if (server == null || player == null) {
			return;
		}
		UUID id = player.getUUID();
		concealSpectator(server, player);
		LAST_PLAYER_CHUNK.remove(id);
		CAMERA_RESYNC_UNTIL.remove(id);
		PLAYER_ATTACH_READY_TICK.put(id, server.getTickCount() + 2L);
		refreshPlayerTracking(server);
	}

	/** Выбирает точку старта AudioPlayer: позиция первого игрока (если включено) либо камеры. */
	private static Vec3 resolveAudioOrigin(MinecraftServer server, ServerLevel level, ModConfig.Cutscene settings) {
		if (settings.audioPlayerFollowOrigin) {
			Vec3 viewer = getPrimaryViewerPos(level);
			if (viewer != null) {
				return viewer;
			}
		}
		return cutsceneCameraPos;
	}

	/**
	 * Переводит загруженные чанки вокруг всех участников и камеры в {@code minecraft:snowy_plains},
	 * чтобы ванильные клиенты рисовали снег вместо дождя. Неблокирующе и с лимитом 4 чанка за тик.
	 */
	private static void applySnowBiomeAroundViewers(MinecraftServer server, ServerLevel level,
			ModConfig.Cutscene settings) {
		if (level == null || server == null) {
			return;
		}
		if (cachedSnowBiomeLevel != level || cachedSnowBiome == null) {
			try {
				cachedSnowBiome = level.registryAccess()
						.lookupOrThrow(Registries.BIOME)
						.getOrThrow(Biomes.SNOWY_PLAINS);
				cachedSnowBiomeLevel = level;
			} catch (Throwable t) {
				return;
			}
		}
		Holder<Biome> snowBiome = cachedSnowBiome;
		ServerChunkCache chunkSource = level.getChunkSource();
		int radius = Math.max(1, Math.min(8, settings.snowBiomeRadiusChunks));
		List<ChunkPos> centers = new ArrayList<>();
		for (UUID id : EventController.PARTICIPANTS) {
			ServerPlayer player = server.getPlayerList().getPlayer(id);
			if (player != null && player.level() == level) {
				centers.add(player.chunkPosition());
			}
		}
		if (!cutsceneCameraPos.equals(Vec3.ZERO)) {
			ChunkPos camChunk = new ChunkPos(((int) Math.floor(cutsceneCameraPos.x)) >> 4,
					((int) Math.floor(cutsceneCameraPos.z)) >> 4);
			if (!centers.contains(camChunk)) {
				centers.add(camChunk);
			}
		}
		if (centers.isEmpty()) {
			return;
		}
		int maxPerTick = MAX_SNOW_BIOME_CHUNKS_PER_TICK;
		if (hasShots(settings)) {
			ShotFrame currentFrame = shotAt(settings, cutsceneCameraTick);
			if (currentFrame != null && currentFrame.shot().freezeRadius > settings.freezeSingleLayerRadiusThreshold) {
				maxPerTick = Math.min(maxPerTick, 2);
			}
		}
		List<ChunkAccess> updated = null;
		int converted = 0;
		for (ChunkPos center : centers) {
			for (int r = 0; r <= radius && converted < maxPerTick; r++) {
				for (int dz = -r; dz <= r && converted < maxPerTick; dz++) {
					for (int dx = -r; dx <= r && converted < maxPerTick; dx++) {
						if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
							continue;
						}
						int cx = center.x + dx;
						int cz = center.z + dz;
						long key = ChunkPos.asLong(cx, cz);
						if (SNOWED_BIOME_CHUNKS.contains(key)) {
							continue;
						}
						LevelChunk chunk = chunkSource.getChunkNow(cx, cz);
						if (chunk == null) {
							continue;
						}
						SNOWED_BIOME_CHUNKS.add(key);
						chunk.fillBiomesFromNoise((qx, qy, qz, sampler) -> snowBiome,
								chunkSource.randomState().sampler());
						chunk.markUnsaved();
						if (updated == null) {
							updated = new ArrayList<>(maxPerTick);
						}
						updated.add(chunk);
						converted++;
					}
				}
			}
			if (converted >= maxPerTick) {
				break;
			}
		}
		if (updated != null && !updated.isEmpty()) {
			chunkSource.chunkMap.resendBiomesForChunks(updated);
		}
	}

	/** Возвращает координаты активного зрителя/участника для центрирования круга заморозки. */
	static Vec3 getPrimaryViewerPos(ServerLevel level) {
		MinecraftServer server = level.getServer();
		if (server != null) {
			for (UUID id : EventController.PARTICIPANTS) {
				ServerPlayer player = server.getPlayerList().getPlayer(id);
				if (player != null && player.level() == level && player.isAlive()) {
					return player.position();
				}
			}
		}
		if (!level.players().isEmpty()) {
			return level.players().get(0).position();
		}
		if (!cutsceneCameraPos.equals(Vec3.ZERO)) {
			return cutsceneCameraPos;
		}
		if (!EventController.lastFallenPos.equals(Vec3.ZERO)) {
			return EventController.lastFallenPos;
		}
		return EventController.origin;
	}

	// ------------------------------------------------------------------
	// Кат-сцена 0: наблюдение за последним живым
	// ------------------------------------------------------------------

	/**
	 * Пока последний живой игрок не умер, камера всех остальных поднимается вверх
	 * и назад над ним и смотрит на него.
	 */
	static void tickLastStandCamera(MinecraftServer server) {
		ServerPlayer target = lastStandTargetId == null ? null
				: server.getPlayerList().getPlayer(lastStandTargetId);
		if (target == null || !(target.level() instanceof ServerLevel targetLevel)) {
			return;
		}
		lastStandTick++;
		double rise = smoothstep(Math.min(1.0, lastStandTick / LAST_STAND_RAMP_TICKS));
		double back = 3.5 + 7.5 * rise;
		double up = 3.0 + 13.0 * rise;
		double yawRad = Math.toRadians(target.getYRot());
		Vec3 base = target.position();
		double x = base.x + Math.sin(yawRad) * back;
		double y = base.y + up;
		double z = base.z - Math.cos(yawRad) * back;
		Vec3 look = target.getEyePosition().subtract(x, y, z);
		double horizontal = Math.sqrt(look.x * look.x + look.z * look.z);
		float rawYaw = horizontal > 1.0E-4
				? (float) Math.toDegrees(Math.atan2(-look.x, look.z)) : target.getYRot();
		float yaw = lastStandTick <= 1L ? rawYaw : unwrapYaw(cutsceneCameraYaw, rawYaw);
		float pitch = clampPitch((float) Math.toDegrees(Math.atan2(-look.y, Math.max(1.0E-4, horizontal))));
		setCameraState(x, y, z, yaw, pitch);
		syncSpectators(server, targetLevel, ModConfig.get().cutscene, x, y, z, yaw, pitch, lastStandTick <= 1L);
	}

	/** Завершает кат-сцену 0 (последним живым перестал быть один игрок). */
	static void stopLastStand(MinecraftServer server) {
		lastStandActive = false;
		lastStandTargetId = null;
		stopCamera(server);
	}

	// ------------------------------------------------------------------
	// Предзагрузка чанков (скользящее окно кадров)
	// ------------------------------------------------------------------

	static void resetCutscenePreload() {
		clearCutscenePreloadTickets();
		CUTSCENE_PRELOAD_PLAN.clear();
		cutscenePreloadCursor = 0;
		cutscenePreloadPlanBuilt = false;
	}

	private static final int PRELOAD_TICKET_RADIUS = 1;

	private static void clearCutscenePreloadTickets() {
		for (PreloadTicket ticket : CUTSCENE_PRELOAD_TICKETS) {
			try {
				ticket.level().getChunkSource().removeTicketWithRadius(
						TicketType.PLAYER_LOADING, ticket.pos(), PRELOAD_TICKET_RADIUS);
			} catch (Throwable ignored) {
			}
		}
		CUTSCENE_PRELOAD_TICKETS.clear();
		CUTSCENE_PRELOAD_TICKET_KEYS.clear();
	}

	/** Выгружает тикеты уже завершившихся кадров, освобождая память и кеш чанков. */
	private static void evictOldPreloadTickets(int currentShotIndex) {
		if (CUTSCENE_PRELOAD_TICKETS.isEmpty()) {
			return;
		}
		Iterator<PreloadTicket> it = CUTSCENE_PRELOAD_TICKETS.iterator();
		while (it.hasNext()) {
			PreloadTicket ticket = it.next();
			if (ticket.shotIndex() < currentShotIndex) {
				try {
					ticket.level().getChunkSource().removeTicketWithRadius(
							TicketType.PLAYER_LOADING, ticket.pos(), PRELOAD_TICKET_RADIUS);
				} catch (Throwable ignored) {
				}
				CUTSCENE_PRELOAD_TICKET_KEYS.remove(ChunkPos.asLong(ticket.pos().x, ticket.pos().z));
				it.remove();
			}
		}
	}

	private static void buildCutscenePreloadPlan(ModConfig.Cutscene settings) {
		CUTSCENE_PRELOAD_PLAN.clear();
		cutscenePreloadCursor = 0;
		cutscenePreloadPlanBuilt = true;
		if (settings.preloadRadius <= 0 || settings.shots == null) {
			return;
		}
		int radius = Math.max(1, Math.min(10, settings.preloadRadius));
		Set<Long> seen = new HashSet<>();
		for (int index = 0; index < settings.shots.size(); index++) {
			ModConfig.Shot shot = settings.shots.get(index);
			if (shot == null) {
				continue;
			}
			double endX = shot.x + shot.dx;
			double endZ = shot.z + shot.dz;
			addPreloadArea(index, shot.x, shot.z, radius, seen);
			addPreloadArea(index, endX, endZ, radius, seen);
			double span = Math.sqrt(shot.dx * shot.dx + shot.dz * shot.dz);
			int samples = (int) (span / 16.0);
			for (int s = 1; s < samples; s++) {
				double t = s / (double) samples;
				addPreloadArea(index, shot.x + shot.dx * t, shot.z + shot.dz * t, radius, seen);
			}
			if (!settings.freezeCenterOnPlayer
					&& ("fill".equals(shot.freezeMode) || "surface".equals(shot.freezeMode))) {
				addPreloadArea(index, shot.freezeX, shot.freezeZ, radius, seen);
			}
		}
	}

	private static void addPreloadArea(int shotIndex, double blockX, double blockZ,
			int radiusChunks, Set<Long> seen) {
		ChunkPos center = new ChunkPos(((int) Math.floor(blockX)) >> 4, ((int) Math.floor(blockZ)) >> 4);
		for (int ring = 0; ring <= radiusChunks; ring++) {
			for (int dz = -ring; dz <= ring; dz++) {
				for (int dx = -ring; dx <= ring; dx++) {
					if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) {
						continue;
					}
					addPreloadChunk(shotIndex, new ChunkPos(center.x + dx, center.z + dz), seen);
				}
			}
		}
	}

	private static void addPreloadChunk(int shotIndex, ChunkPos pos, Set<Long> seen) {
		long key = ChunkPos.asLong(pos.x, pos.z);
		if (seen.add(key)) {
			CUTSCENE_PRELOAD_PLAN.add(new PreloadRequest(shotIndex, pos));
		}
	}

	/** Прогрев чанков первых кадров ещё во время боя/мороза. */
	static void beginPreload(MinecraftServer server, ModConfig config) {
		ServerLevel level = EventController.eventLevel != null ? EventController.eventLevel : server.overworld();
		resetCutscenePreload();
		tickCutscenePreload(level, config.cutscene, 0);
	}

	/** Вызывается каждый серверный тик вне кат-сцены (пока идёт ивент). */
	static void tickWarmupPreload(MinecraftServer server, ModConfig config) {
		if (EventController.phase == EventController.Phase.IDLE
				|| EventController.phase == EventController.Phase.CUTSCENE) {
			return;
		}
		ServerLevel level = EventController.eventLevel != null ? EventController.eventLevel : server.overworld();
		tickCutscenePreload(level, config.cutscene, 0);
	}

	/**
	 * Добавляет заявки только в окне {@code [currentShotIndex .. currentShotIndex + preloadKeepAheadShots]},
	 * чтобы не удерживать сотни чанков всех кадров одновременно.
	 */
	private static void tickCutscenePreload(ServerLevel level, ModConfig.Cutscene settings,
			int currentShotIndex) {
		if (settings.shots == null) {
			return;
		}
		if (!cutscenePreloadPlanBuilt) {
			buildCutscenePreloadPlan(settings);
		}
		if (settings.preloadRadius <= 0) {
			return;
		}
		int keepAhead = Math.max(0, settings.preloadKeepAheadShots);
		int maxAllowedShot = currentShotIndex + keepAhead;
		int limit = Math.max(1, settings.preloadTicketsPerTick);
		int added = 0;
		int attempts = 0;
		while (added < limit && cutscenePreloadCursor < CUTSCENE_PRELOAD_PLAN.size()
				&& attempts++ < 256) {
			PreloadRequest request = CUTSCENE_PRELOAD_PLAN.get(cutscenePreloadCursor);
			if (request.shotIndex() > maxAllowedShot) {
				break;
			}
			cutscenePreloadCursor++;
			if (request.shotIndex() < currentShotIndex) {
				continue;
			}
			if (addPreloadTicket(level, request.shotIndex(), request.pos())) {
				added++;
			}
		}
	}

	private static boolean addPreloadTicket(ServerLevel level, int shotIndex, ChunkPos pos) {
		long key = ChunkPos.asLong(pos.x, pos.z);
		if (!CUTSCENE_PRELOAD_TICKET_KEYS.add(key)) {
			return false;
		}
		CUTSCENE_PRELOAD_TICKETS.add(new PreloadTicket(level, pos, shotIndex));
		level.getChunkSource().addTicketWithRadius(TicketType.PLAYER_LOADING, pos, PRELOAD_TICKET_RADIUS);
		return true;
	}

	// ------------------------------------------------------------------
	// Видимость игроков и синхронизация трекинга
	// ------------------------------------------------------------------

	static boolean shouldHide(Entity entity, ServerPlayer viewer) {
		return EventController.phase == EventController.Phase.CUTSCENE
				&& viewer != null && entity instanceof ServerPlayer target && target != viewer;
	}

	static void refreshPlayerTracking(MinecraftServer server) {
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (player.level() instanceof ServerLevel level) {
				level.getChunkSource().move(player);
			}
		}
	}

	static void hideCutsceneSpectators(MinecraftServer server) {
		Scoreboard board = server.getScoreboard();
		PlayerTeam team = board.getPlayerTeam(EventController.CUTSCENE_TEAM);
		if (team == null) {
			team = board.addPlayerTeam(EventController.CUTSCENE_TEAM);
		}
		team.setSeeFriendlyInvisibles(false);
		team.setNameTagVisibility(Team.Visibility.NEVER);
		team.setCollisionRule(Team.CollisionRule.NEVER);
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (player.isSpectator()) {
				concealSpectator(server, player);
			}
		}
	}

	static void concealSpectator(MinecraftServer server, ServerPlayer player) {
		player.setInvisible(true);
		Scoreboard board = server.getScoreboard();
		PlayerTeam team = board.getPlayerTeam(EventController.CUTSCENE_TEAM);
		if (team == null) {
			team = board.addPlayerTeam(EventController.CUTSCENE_TEAM);
			team.setSeeFriendlyInvisibles(false);
			team.setNameTagVisibility(Team.Visibility.NEVER);
			team.setCollisionRule(Team.CollisionRule.NEVER);
		}
		board.addPlayerToTeam(player.getScoreboardName(), team);
	}

	static void revealCutsceneSpectators(MinecraftServer server) {
		Scoreboard board = server.getScoreboard();
		PlayerTeam team = board.getPlayerTeam(EventController.CUTSCENE_TEAM);
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			player.setInvisible(false);
			if (team != null) {
				board.removePlayerFromTeam(player.getScoreboardName(), team);
			}
		}
		if (team != null) {
			board.removePlayerTeam(team);
		}
	}

	// ------------------------------------------------------------------
	// Кадры и позиция камеры
	// ------------------------------------------------------------------

	private static boolean hasShots(ModConfig.Cutscene settings) {
		if (settings.shots == null) {
			return false;
		}
		for (ModConfig.Shot shot : settings.shots) {
			if (shot != null) {
				return true;
			}
		}
		return false;
	}

	private static int cutsceneDurationTicks(ModConfig.Cutscene settings) {
		if (hasShots(settings)) {
			long total = 0L;
			for (ModConfig.Shot shot : settings.shots) {
				if (shot != null) {
					total += Math.max(1, shot.ticks);
				}
			}
			if (total > 0L) {
				return (int) Math.min(Integer.MAX_VALUE, total);
			}
		}
		return (int) Math.max(1L, settings.durationTicks);
	}

	static ShotFrame shotAt(ModConfig.Cutscene settings, long tick) {
		if (!hasShots(settings)) {
			return null;
		}
		long walked = 0L;
		for (int i = 0; i < settings.shots.size(); i++) {
			ModConfig.Shot shot = settings.shots.get(i);
			if (shot == null) {
				continue;
			}
			long span = Math.max(1, shot.ticks);
			if (tick < walked + span) {
				return new ShotFrame(i, shot, Math.max(0L, tick - walked), span);
			}
			walked += span;
		}
		for (int i = settings.shots.size() - 1; i >= 0; i--) {
			ModConfig.Shot shot = settings.shots.get(i);
			if (shot != null) {
				long span = Math.max(1, shot.ticks);
				return new ShotFrame(i, shot, span, span);
			}
		}
		return null;
	}

	private static float clampPitch(float pitch) {
		return Math.max(-90.0f, Math.min(90.0f, pitch));
	}

	/** Убирает скачок угла на границе -180° / +180° для плавной интерполяции поворота. */
	private static float unwrapYaw(float previous, float next) {
		float delta = (next - previous) % 360.0f;
		if (delta > 180.0f) {
			delta -= 360.0f;
		} else if (delta < -180.0f) {
			delta += 360.0f;
		}
		return previous + delta;
	}

	private static void setCameraState(double x, double y, double z, float yaw, float pitch) {
		cutsceneCameraPos = new Vec3(x, y, z);
		cutsceneCameraYaw = yaw;
		cutsceneCameraPitch = pitch;
	}

	private static void refreshShotFocus(ServerLevel level, int shotIndex, double x, double y, double z) {
		if (shotIndex == lastCameraShotIndex) {
			return;
		}
		lastCameraShotIndex = shotIndex;
		int bx = (int) Math.floor(x);
		int bz = (int) Math.floor(z);
		if (!level.getChunkSource().hasChunk(bx >> 4, bz >> 4)) {
			cutsceneFocus = new Vec3(x, y - 0.5, z);
			return;
		}
		int groundY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
		double focusY;
		if (y - groundY > 3.5) {
			focusY = groundY;
		} else if (groundY - y > 3.5) {
			focusY = y - 1.5;
		} else {
			focusY = y - 0.5;
		}
		cutsceneFocus = new Vec3(x, focusY, z);
	}

	private static Vec3 cutsceneAudioCenter(ModConfig.Cutscene settings) {
		return hasShots(settings) ? cutsceneCameraPos : cutsceneFocus.add(0.0, 1.0, 0.0);
	}

	private static void updateShotCameraState(ServerLevel level, ShotFrame frame) {
		ModConfig.Shot shot = frame.shot();
		double eased = smoothstep(frame.progress());
		double x = shot.x + shot.dx * eased;
		double y = shot.y + shot.dy * eased;
		double z = shot.z + shot.dz * eased;
		float yaw = (float) (shot.yaw + shot.dyaw * eased);
		float pitch = clampPitch((float) (shot.pitch + shot.dpitch * eased));
		setCameraState(x, y, z, yaw, pitch);
		refreshShotFocus(level, frame.index(), x, y, z);
	}

	private static void updateWaypointCameraState(ModConfig.Cutscene settings, long tick) {
		List<ModConfig.Waypoint> points = settings.waypoints;
		if (points == null || points.isEmpty()) {
			return;
		}
		long total = 0L;
		for (ModConfig.Waypoint point : points) {
			total += Math.max(1, point.ticks);
		}
		if (total <= 0L) {
			return;
		}
		long progress = Math.min(tick, total);
		Vec3 origin = EventController.origin;
		double posX = origin.x;
		double posY = origin.y;
		double posZ = origin.z;
		double lookX = 0.0;
		double lookY = 0.0;
		double lookZ = 1.0;
		long walked = 0L;
		for (ModConfig.Waypoint point : points) {
			long span = Math.max(1, point.ticks);
			double targetX = origin.x + point.x;
			double targetY = origin.y + point.y;
			double targetZ = origin.z + point.z;
			if (progress <= walked + span) {
				float t = (float) (progress - walked) / (float) span;
				t = t * t * (3.0f - 2.0f * t);
				double startX = posX;
				double startY = posY;
				double startZ = posZ;
				posX += (targetX - posX) * t;
				posY += (targetY - posY) * t;
				posZ += (targetZ - posZ) * t;
				lookX = targetX - posX;
				lookY = targetY - posY;
				lookZ = targetZ - posZ;
				if (lookX * lookX + lookY * lookY + lookZ * lookZ < 1.0E-4) {
					lookX = targetX - startX;
					lookY = targetY - startY;
					lookZ = targetZ - startZ;
				}
				break;
			}
			walked += span;
			posX = targetX;
			posY = targetY;
			posZ = targetZ;
		}
		if (settings.lookAtLastPlayer) {
			double focusX = cutsceneFocus.x - posX;
			double focusY = cutsceneFocus.y + 1.0 - posY;
			double focusZ = cutsceneFocus.z - posZ;
			if (focusX * focusX + focusY * focusY + focusZ * focusZ > 2.25) {
				lookX = focusX;
				lookY = focusY;
				lookZ = focusZ;
			}
		}
		double lengthSq = lookX * lookX + lookY * lookY + lookZ * lookZ;
		float rawYaw = lengthSq > 1.0E-4
				? (float) Math.toDegrees(Math.atan2(-lookX, lookZ)) : 0.0f;
		float yaw = tick <= 0L ? rawYaw : unwrapYaw(cutsceneCameraYaw, rawYaw);
		float pitch = lengthSq > 1.0E-4
				? (float) Math.toDegrees(Math.atan2(-lookY, Math.sqrt(lookX * lookX + lookZ * lookZ))) : 0.0f;
		setCameraState(posX, posY, posZ, yaw, clampPitch(pitch));
	}

	/** Квинтическая кривая плавного старта/финиша (smootherstep). */
	private static double smoothstep(double t) {
		double c = Math.max(0.0, Math.min(1.0, t));
		return c * c * c * (c * (c * 6.0 - 15.0) + 10.0);
	}

	// ------------------------------------------------------------------
	// Главы и драматургия
	// ------------------------------------------------------------------

	private static void tickCutsceneChapters(MinecraftServer server, ServerLevel level,
			ModConfig.Cutscene settings, long durationTicks) {
		double duration = Math.max(1L, durationTicks);
		checkChapter(server, level, settings, 0, settings.chapter1At, settings.chapter1Title, settings.chapter1Subtitle, duration, false);
		checkChapter(server, level, settings, 1, settings.chapter2At, settings.chapter2Title, settings.chapter2Subtitle, duration, false);
		checkChapter(server, level, settings, 2, settings.chapter3At, settings.chapter3Title, settings.chapter3Subtitle, duration, false);
		checkChapter(server, level, settings, 3, settings.finalAt, settings.finalTitle, settings.finalSubtitle, duration, true);
	}

	private static void checkChapter(MinecraftServer server, ServerLevel level, ModConfig.Cutscene settings,
			int index, double atFraction, String title, String subtitle, double duration, boolean finale) {
		if (CUTSCENE_CHAPTERS_SHOWN[index]) {
			return;
		}
		long moment = Math.round(Math.max(0.0, Math.min(1.0, atFraction)) * duration);
		if (EventController.phaseTick < moment) {
			return;
		}
		CUTSCENE_CHAPTERS_SHOWN[index] = true;
		EventController.showTitle(server, title, subtitle, 10, finale ? 46 : 44, finale ? 18 : 16);
		if (settings.dramatic && !level.players().isEmpty()) {
			cutsceneChapterCue(level, settings, index);
		}
	}

	private static void cutsceneChapterCue(ServerLevel level, ModConfig.Cutscene settings, int chapter) {
		Vec3 center = cutsceneFocus.add(0.0, 1.0, 0.0);
		Vec3 audio = cutsceneAudioCenter(settings);
		switch (chapter) {
			case 0 -> {
				Fx.sound(level, audio, SoundEvents.WARDEN_HEARTBEAT, SoundSource.AMBIENT, 1.8f, 0.6f);
				Fx.particles(level, center, ParticleTypes.SNOWFLAKE, 36, 1.6, 0.03);
				Fx.particles(level, cutsceneFocus.add(0.0, 0.2, 0.0), ParticleTypes.WHITE_ASH, 24, 1.2, 0.02);
			}
			case 1 -> {
				Fx.sound(level, audio, SoundEvents.BELL_BLOCK, SoundSource.AMBIENT, 2.0f, 0.5f);
				Fx.sound(level, audio, SoundEvents.WARDEN_ROAR, SoundSource.AMBIENT, 0.55f, 0.5f);
				Fx.shake(level, audio, 3.2f, ParticleTypes.EXPLOSION);
				Fx.ring(level, cutsceneFocus.add(0.0, 0.2, 0.0), 1.6, 24, ParticleTypes.SNOWFLAKE, 0.06);
			}
			case 2 -> {
				Fx.sound(level, audio, SoundEvents.BREEZE_WHIRL, SoundSource.AMBIENT, 1.8f, 0.5f);
				Fx.sound(level, audio, SoundEvents.GLASS_PLACE, SoundSource.AMBIENT, 1.4f, 0.5f);
				startCutscenePulse();
			}
			default -> {
				Fx.sound(level, audio, SoundEvents.BELL_RESONATE, SoundSource.AMBIENT, 2.2f, 0.5f);
				Fx.sound(level, audio, SoundEvents.WITHER_SPAWN, SoundSource.AMBIENT, 0.6f, 0.5f);
				startCutscenePulse();
				Fx.particles(level, center, ParticleTypes.EXPLOSION_EMITTER, 2, 0.6, 0.0);
				Fx.ring(level, cutsceneFocus.add(0.0, 0.2, 0.0), 3.2, 36, ParticleTypes.SNOWFLAKE, 0.08);
				Fx.shake(level, audio, 5.0f, ParticleTypes.EXPLOSION);
			}
		}
	}

	private static void startCutscenePulse() {
		cutscenePulseTicks = CUTSCENE_PULSE_TOTAL;
	}

	private static void tickCutsceneDrama(ServerLevel level, ModConfig.Cutscene settings, long durationTicks) {
		if (level.players().isEmpty()) {
			return;
		}
		double duration = Math.max(1L, durationTicks);
		double progress = Math.max(0.0, Math.min(1.0, EventController.phaseTick / duration));
		Vec3 center = cutsceneFocus.add(0.0, 1.0, 0.0);
		Vec3 audio = cutsceneAudioCenter(settings);

		if (EventController.phaseTick % 4L == 0L) {
			double radius = 1.8 + 6.5 * progress;
			double spin = EventController.phaseTick * 0.075;
			for (int arm = 0; arm < 2; arm++) {
				for (int i = 0; i < 3; i++) {
					double angle = spin + arm * Math.PI + i * 0.32 + arm * 0.5;
					double r = radius * (0.5 + 0.5 * i / 2.0);
					double x = center.x + Math.cos(angle) * r;
					double z = center.z + Math.sin(angle) * r;
					double y = center.y + 0.2 + ((i * 0.9 + EventController.phaseTick * 0.06 + arm * 2.1) % 4.2);
					level.sendParticles(ParticleTypes.SNOWFLAKE, x, y, z, 1, 0.02, 0.04, 0.02, 0.01);
					if (i == 2) {
						level.sendParticles(ParticleTypes.WHITE_ASH, x, y, z, 1, 0.03, 0.04, 0.03, 0.01);
					}
				}
			}
		}

		if (cutscenePulseTicks > 0) {
			if ((cutscenePulseTicks & 1) == 0) {
				double t = 1.0 - cutscenePulseTicks / (double) CUTSCENE_PULSE_TOTAL;
				double r = 1.0 + 22.0 * t;
				int points = 16;
				for (int i = 0; i < points; i++) {
					double angle = Math.PI * 2.0 * i / points + t * 0.5;
					double x = cutsceneFocus.x + Math.cos(angle) * r;
					double z = cutsceneFocus.z + Math.sin(angle) * r;
					double y = cutsceneFocus.y + 0.2 + 1.2 * t;
					level.sendParticles(ParticleTypes.SNOWFLAKE, x, y, z, 1, 0.04, 0.06, 0.04, 0.0);
					if (i % 4 == 0) {
						level.sendParticles(ParticleTypes.WHITE_ASH, x, y, z, 1, 0.02, 0.02, 0.02, 0.0);
					}
				}
			}
			cutscenePulseTicks--;
		}

		if (cutsceneBellCooldown > 0) {
			cutsceneBellCooldown--;
		}
		if (cutsceneBellCooldown <= 0) {
			cutsceneBellCooldown = Math.max(36, (int) Math.round(110 - 50 * progress));
			Fx.sound(level, audio, SoundEvents.WARDEN_HEARTBEAT, SoundSource.AMBIENT,
					1.0f + 0.6f * (float) progress, 0.78f - 0.24f * (float) progress);
		}
	}

	// ------------------------------------------------------------------
	// Жизненный цикл
	// ------------------------------------------------------------------

	static void release(MinecraftServer server) {
		AudioPlayerBridge.stop();
		stopCamera(server);
		resetCutscenePreload();
		CutsceneFreeze.reset();
	}

	static void resetState() {
		discardCameraEntity();
		LAST_PLAYER_CHUNK.clear();
		SAVED_SPECTATOR_CHUNK_RULES.clear();
		cutsceneFocus = Vec3.ZERO;
		cutsceneCameraPos = Vec3.ZERO;
		cutsceneCameraYaw = 0.0f;
		cutsceneCameraPitch = 0.0f;
		cutsceneCameraTick = 0L;
		lastCameraShotIndex = -1;
		lastSyncedShotIndex = -1;
		for (int i = 0; i < CUTSCENE_CHAPTERS_SHOWN.length; i++) {
			CUTSCENE_CHAPTERS_SHOWN[i] = false;
		}
		cutscenePulseTicks = 0;
		cutsceneBellCooldown = 0;
		lastStandActive = false;
		lastStandTick = 0L;
		lastStandTargetId = null;
		CutsceneFreeze.reset();
		clearCutscenePreloadTickets();
		CUTSCENE_PRELOAD_PLAN.clear();
		cutscenePreloadCursor = 0;
		cutscenePreloadPlanBuilt = false;
	}
}
