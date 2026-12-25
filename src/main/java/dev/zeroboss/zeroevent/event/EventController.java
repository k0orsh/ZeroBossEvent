package dev.zeroboss.zeroevent.event;

import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.world.InteractionResult;
import com.mojang.math.Transformation;
import dev.zeroboss.zeroevent.ZeroBossEvent;
import dev.zeroboss.zeroevent.config.ModConfig;
import dev.zeroboss.zeroevent.mixin.MobAccessor;
import dev.zeroboss.zeroevent.util.AudioPlayerBridge;
import dev.zeroboss.zeroevent.util.Fx;
import dev.zeroboss.zeroevent.util.Texts;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.players.UserBanListEntry;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.golem.SnowGolem;
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemCooldowns;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.Team;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Серверный конечный автомат ивента: босс → ударная волна → мерзлота → кат-сцена.
 *
 * <p>Все позиции/таймеры считаются на сервере. Клиент не может двигать
 * замороженного игрока: каждый тик ему отправляется телепорт на точку фиксации,
 * при этом вращение передаётся относительным, поэтому осматриваться можно.</p>
 */
public final class EventController {
	public static final String FROZEN_TAG = "zbe_frozen";
	public static final String SHOCK_TAG = "zbe_shock";
	public static final String BOSS_TAG = "zbe_snowman";
	static final String CUTSCENE_TEAM = "zbe_cutscene";

	/** Сохранить текущий взгляд клиента при телепорте-фиксации. */
	private static final Set<Relative> KEEP_ROTATION = Set.of(Relative.Y_ROT, Relative.X_ROT);

	/** Тики телеграфа «Снежного шага» (растворение в метели). */
	private static final int BLINK_TELEGRAPH_TICKS = 12;
	/** Тики расходящейся волны «Стужи» после срабатывания. */
	private static final int NOVA_WAVE_TICKS = 12;
	private static final int ABILITY_FROSTFALL = 1;
	private static final int ABILITY_NOVA = 2;
	private static final int ABILITY_DASH = 3;
	private static final int ABILITY_ANTIAIR = 4;
	private static final int[] CYCLE_PHASE1 = {ABILITY_FROSTFALL, ABILITY_ANTIAIR, ABILITY_NOVA};
	private static final int[] CYCLE_PHASE2 = {ABILITY_FROSTFALL, ABILITY_DASH, ABILITY_ANTIAIR, ABILITY_NOVA, ABILITY_FROSTFALL, ABILITY_DASH};
	private static final int[] CYCLE_PHASE3 = {ABILITY_FROSTFALL, ABILITY_NOVA, ABILITY_ANTIAIR, ABILITY_DASH, ABILITY_FROSTFALL, ABILITY_NOVA, ABILITY_DASH};

	enum Phase {
		IDLE, BOSS, SHOCK, FROST, CUTSCENE
	}

	private record BorderSnapshot(double size, double centerX, double centerZ, double damage,
								  int warningBlocks, int warningTime) {
	}

	static Phase phase = Phase.IDLE;
	static long phaseTick;
	private static SnowGolem boss;
	static ServerLevel eventLevel;
	static Vec3 origin = Vec3.ZERO;
	private static ServerBossEvent bar;
	private static boolean titleShown;
	private static boolean lastPlayerAnnounced;
	private static int attackCooldown;
	private static int spawnIntroTicksLeft;
	private static boolean spawnTitleShown;
	private static boolean attackCharging;
	private static int ambientSoundCooldown;
	private static boolean spawnLandingPending;
	private static Vec3 lastBossPosition = Vec3.ZERO;
	private static int repositionCooldown;
	private static BorderSnapshot borderSnapshot;

	// Бой: фазы и спецприёмы.
	private static int currentPhase = 1;
	private static int transitionTicksLeft;
	private static int transitionTotalTicks;
	private static int specialCooldown;
	private static int specialCycleIndex;
	private static int recoveryTicksLeft;
	private static final List<FrostfallZone> FROSTFALL_ZONES = new ArrayList<>();
	private static int novaTicksLeft;
	private static int novaTotalTicks;
	private static int novaWaveTicksLeft;
	private static Vec3 novaCenter = Vec3.ZERO;
	private static int dashTelegraphLeft;
	private static int dashTelegraphTotal;
	private static int dashTicksLeft;
	private static Vec3 dashDir = Vec3.ZERO;
	private static final Set<UUID> DASH_HIT = new HashSet<>();
	private static int blinkTicksLeft;
	private static Vec3 blinkTarget;
	private static int blinkCooldown;
	private static double dashDistance;
	private static int phase3LightningCooldown;
	private static int introStrikesDone;
	private static boolean introRoarPlayed;
	private static int landingAftermathTicks;
	private static Vec3 landingCenter = Vec3.ZERO;

	// Анти-воздух: «Сбивающий порыв» против элитр, булавы и игроков в воздухе.
	private static int antiAirTicksLeft;
	private static int antiAirTotalTicks;
	private static int antiAirReactCooldown;
	private static int maceCounterCooldown;
	private static int maceSlamFxCooldown;
	private static UUID antiAirTargetId;
	/** Отложенный удар вниз после серии попаданий булавой (ждёт 1 тик — после «Порыва ветра»). */
	private static final Map<UUID, Integer> PENDING_MACE_SLAM = new HashMap<>();
	/** Сколько тиков после срабатывания защиты удерживать игрока у земли, запрещая повторный отскок. */
	private static final Map<UUID, Integer> MACE_PIN_TICKS = new HashMap<>();
	/** Счётчик серии ударов булавой и время сброса окна (в тиках фазы боя). */
	private static final Map<UUID, Integer> MACE_COMBO_COUNT = new HashMap<>();
	private static final Map<UUID, Long> MACE_COMBO_RESET_TICK = new HashMap<>();
	/** Предыдущая Y-координата игрока для надёжного отлова подброса «Порывом ветра», даже если server deltaMovement устарел. */
	private static final Map<UUID, Double> LAST_PLAYER_Y = new HashMap<>();

	// Погода на время ивента (сохраняем исходное состояние и восстанавливаем при cleanup).
	private static boolean weatherSnapshotSaved;
	private static boolean savedRaining;
	private static boolean savedThundering;
	private static int weatherRefreshCooldown;

	// Периодическая блокировка булавы/трезубца/копий в Phase.BOSS и ручные команды.
	private static int weaponLockIntervalTicks;
	private static int weaponLockRemainingTicks;
	private static boolean weaponLockManual;
	private static int weaponLockRefreshTicks;
	private static final Map<UUID, Long> WEAPON_LOCK_NOTICE_TICK = new HashMap<>();
	private static List<String> cachedLockedItemIds = List.of();
	private static final Set<Item> CACHED_LOCKED_ITEMS = new HashSet<>();
	private static final Set<Identifier> CACHED_LOCKED_GROUPS = new HashSet<>();
	/** Отложенные кулдауны (применяются на следующем тике, чтобы не блокировать текущее использование). */
	private static final Map<UUID, Map<Identifier, Integer>> PENDING_ITEM_COOLDOWNS = new HashMap<>();

	/** Место гибели последнего павшего игрока — фокус финальной сцены. */
	static Vec3 lastFallenPos = Vec3.ZERO;

	static final Set<UUID> PARTICIPANTS = new HashSet<>();
	static final Set<UUID> DEAD = new HashSet<>();
	static final Set<UUID> SHOCKED = new HashSet<>();
	static final Set<UUID> PENDING_RESPAWN = new HashSet<>();
	static final Map<UUID, Double> FROST = new HashMap<>();
	static final Map<UUID, Long> DOOMED = new HashMap<>();
	static final Map<UUID, Vec3> FREEZE_ANCHOR = new HashMap<>();
	static final Map<UUID, GameType> ORIGINAL_MODE = new HashMap<>();

	private EventController() {
	}

	public static void register() {
		ServerTickEvents.END_SERVER_TICK.register(EventController::tick);
		ServerLivingEntityEvents.ALLOW_DAMAGE.register(EventController::allowDamage);
		ServerLivingEntityEvents.AFTER_DEATH.register(EventController::afterDeath);
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> onJoin(handler.getPlayer(), server));
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> onDisconnect(handler.getPlayer(), server));
		ServerLifecycleEvents.SERVER_STARTED.register(EventController::removeOrphanBosses);
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> cleanup(server, false));

		// Блокировка действий у замороженных игроков (FROZEN_TAG) и при блокировке оружия
		AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
			if (!world.isClientSide() && player.getTags().contains(FROZEN_TAG)) {
				return InteractionResult.FAIL;
			}
			if (!world.isClientSide() && LightOrbManager.isOrbEntity(entity)) {
				return LightOrbManager.hit(player, entity)
						? InteractionResult.SUCCESS : InteractionResult.FAIL;
			}
			if (!world.isClientSide() && isWeaponLockActive()
					&& isLockedWeaponStack(player.getMainHandItem())) {
				if (player instanceof ServerPlayer sp) {
					notifyWeaponLocked(sp, ModConfig.get());
				}
				return InteractionResult.FAIL;
			}
			return InteractionResult.PASS;
		});
		AttackBlockCallback.EVENT.register((player, world, hand, pos, direction) -> {
			if (!world.isClientSide() && player.getTags().contains(FROZEN_TAG)) {
				return InteractionResult.FAIL;
			}
			return InteractionResult.PASS;
		});
		UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
			if (!world.isClientSide() && player.getTags().contains(FROZEN_TAG)) {
				return InteractionResult.FAIL;
			}
			if (!world.isClientSide() && phase == Phase.FROST && player instanceof ServerPlayer sp) {
				scheduleFrostItemCooldown(sp, player.getItemInHand(hand), ModConfig.get().frost);
			}
			return InteractionResult.PASS;
		});
		UseItemCallback.EVENT.register((player, world, hand) -> {
			if (!world.isClientSide()) {
				if (player.getTags().contains(FROZEN_TAG)) {
					return InteractionResult.FAIL;
				}
				ItemStack held = player.getItemInHand(hand);
				if (isWeaponLockActive() && isLockedWeaponStack(held)) {
					if (player instanceof ServerPlayer sp) {
						notifyWeaponLocked(sp, ModConfig.get());
					}
					return InteractionResult.FAIL;
				}
				if (phase == Phase.FROST && player instanceof ServerPlayer sp) {
					scheduleFrostItemCooldown(sp, held, ModConfig.get().frost);
				}
			}
			return InteractionResult.PASS;
		});
		// Удары по сферам света и запрет действий в заморозке / с боссом
		UseEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
			if (!world.isClientSide()) {
				if (player.getTags().contains(FROZEN_TAG) || entity.getTags().contains(BOSS_TAG)) {
					return InteractionResult.FAIL;
				}
				if (LightOrbManager.isOrbEntity(entity)) {
					return InteractionResult.FAIL;
				}
			}
			return InteractionResult.PASS;
		});
	}

	public static String start(MinecraftServer server, ServerPlayer sender) {
		ModConfig config = ModConfig.get();
		if (!config.general.enabled) {
			return config.messages.disabled;
		}
		if (phase != Phase.IDLE) {
			return config.messages.alreadyRunning;
		}

		List<ServerPlayer> players = new ArrayList<>();
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (isEligible(player)) {
				players.add(player);
			}
		}
		if (players.isEmpty()) {
			return config.messages.noPlayers;
		}

		eventLevel = sender != null && sender.level() instanceof ServerLevel level ? level : server.overworld();
		origin = sender != null ? sender.position() : spawnPosition(eventLevel);

		PARTICIPANTS.clear();
		DEAD.clear();
		SHOCKED.clear();
		PENDING_RESPAWN.clear();
		FROST.clear();
		DOOMED.clear();
		FREEZE_ANCHOR.clear();
		ORIGINAL_MODE.clear();
		resetCombatState();
		attackCooldown = config.boss.attackIntervalTicks;
		spawnIntroTicksLeft = (int) Math.min(Integer.MAX_VALUE, config.boss.spawnIntroTicks);
		ambientSoundCooldown = 40;
		phaseTick = 0L;

		for (ServerPlayer player : players) {
			UUID id = player.getUUID();
			PARTICIPANTS.add(id);
			FROST.put(id, config.frost.start);
			ORIGINAL_MODE.put(id, player.gameMode());
		}

		snapshotBorder(server);
		boss = spawnBoss(eventLevel);
		if (boss == null) {
			restoreBorder(server);
			clearState();
			return config.messages.spawnFailed;
		}

		phase = Phase.BOSS;
		weaponLockIntervalTicks = Math.max(20, config.boss.weaponLockIntervalSeconds * 20);
		PENDING_ITEM_COOLDOWNS.clear();
		if (config.general.thunderWeather && eventLevel != null) {
			snapshotWeather(eventLevel);
			applyThunderWeather(eventLevel);
		}
		// Заранее (пока идёт бой и мерзлота) прогреваем чанки будущих кадров кат-сцены.
		CutsceneController.beginPreload(server, config);
		openBar(server);
		if (bar != null && spawnIntroTicksLeft > 0) {
			bar.setProgress(0.0f);
		}

		if (config.general.broadcastStart) {
			broadcast(server, config.boss.spawnMessage);
		} else if (sender != null && hasText(config.boss.spawnMessage)) {
			sender.sendSystemMessage(Texts.parse(config.boss.spawnMessage));
		}
		// Интро отключено — всё равно даём короткий удар при появлении.
		if (spawnIntroTicksLeft <= 0 && eventLevel != null) {
			spawnLandingBurst(server, config, eventLevel);
		}
		if (config.cutscene.audioPlayerEnabled) {
			AudioPlayerBridge.prepare(server, config.cutscene.audioTrack);
		}
		return config.messages.startReply;
	}

	public static String shock(MinecraftServer server) {
		ModConfig config = ModConfig.get();
		if (!config.general.enabled || phase != Phase.BOSS) {
			return config.messages.shockNotBoss;
		}
		startShock(server);
		return config.messages.shockReply;
	}

	public static String stop(MinecraftServer server) {
		if (phase == Phase.IDLE) {
			return ModConfig.get().messages.notRunning;
		}
		ModConfig config = ModConfig.get();
		broadcast(server, config.messages.stopReply);
		cleanup(server, true);
		return "";
	}

	/**
	 * Немедленный тестовый запуск финальной кат-сцены (команда /zeroevent cutscene).
	 * Если ивент уже идёт — просто переводит его в кат-сцену; если нет — собирает
	 * всех онлайн-игроков как участников и запускает сцену вокруг исполнителя.
	 */
	public static String cutscene(MinecraftServer server, ServerPlayer sender) {
		ModConfig config = ModConfig.get();
		if (!config.general.enabled) {
			return config.messages.disabled;
		}
		if (phase == Phase.CUTSCENE) {
			return config.messages.alreadyRunning;
		}
		if (boss != null) {
			boss.discard();
			boss = null;
		}
		ServerLevel level = sender != null && sender.level() instanceof ServerLevel sl
				? sl : (eventLevel != null ? eventLevel : server.overworld());
		eventLevel = level;
		if (PARTICIPANTS.isEmpty()) {
			FROST.clear();
			DEAD.clear();
			SHOCKED.clear();
			DOOMED.clear();
			FREEZE_ANCHOR.clear();
			ORIGINAL_MODE.clear();
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				UUID id = player.getUUID();
				PARTICIPANTS.add(id);
				FROST.put(id, config.frost.start);
				ORIGINAL_MODE.put(id, player.gameMode());
			}
			if (config.border.enabled) {
				snapshotBorder(server);
				startBorder(server);
			}
			origin = sender != null ? sender.position() : spawnPosition(level);
		}
		Vec3 focus = sender != null ? sender.position() : null;
		if (focus == null) {
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				focus = player.position();
				break;
			}
		}
		if (focus == null) {
			focus = origin;
		}
		resetCombatState();
		lastFallenPos = focus;
		if (config.cutscene.audioPlayerEnabled) {
			AudioPlayerBridge.prepare(server, config.cutscene.audioTrack);
		}
		CutsceneController.start(server, config);
		return config.messages.cutsceneReply;
	}

	public static boolean isRunning() {
		return phase != Phase.IDLE;
	}

	public static boolean isFrozen(ServerPlayer player) {
		return player != null && player.getTags().contains(FROZEN_TAG);
	}

	/** Во время кат-сцены игроки не видят других игроков (хук для ChunkMap). */
	public static boolean shouldHide(Entity entity, ServerPlayer viewer) {
		return CutsceneController.shouldHide(entity, viewer);
	}

	private static void tick(MinecraftServer server) {
		ModConfig config = ModConfig.get();
		// Отложенные кулдауны (FROST) и таймеры блокировки оружия (включая ручной /lockweapons) работают всегда.
		processPendingItemCooldowns(server);
		tickWeaponLock(server, config);
		if (phase == Phase.IDLE) {
			return;
		}
		tickThunderWeather(config);

		// Босса нельзя увести в лодке/вагонетке: если его посадили — сразу высаживаем.
		preventBossVehicle();
		// Постепенный прогрев чанков кат-сцены, пока ивент ещё не дошёл до финала.
		CutsceneController.tickWarmupPreload(server, config);

		// Эти действия обязаны выполняться каждый тик, даже если тяжёлая логика
		// прорежена через general.tickIntervalTicks.
		processRespawns(server);
		enforceFreeze(server);
		if (phase == Phase.BOSS) {
			tickMaceCounters(server, config);
		}
		if (phase == Phase.FROST && CutsceneController.lastStandActive) {
			if (!PARTICIPANTS.isEmpty() && livingCount() == 0) {
				// Последний живой игрок умер — сцена 0 переходит в финальную кат-сцену (сцена 1).
				CutsceneController.lastStandActive = false;
				CutsceneController.lastStandTargetId = null;
				CutsceneController.start(server, config);
				return;
			}
			CutsceneController.tickLastStandCamera(server);
		}
		if (phase == Phase.CUTSCENE) {
			// Камера и музыка двигаются каждый серверный тик, даже при прореженной логике.
			CutsceneController.tickCamera(server, config);
		}

		if (config.general.tickIntervalTicks > 1
				&& server.getTickCount() % config.general.tickIntervalTicks != 0L) {
			return;
		}
		// Каждый вызов тяжёлой логики покрывает tickIntervalTicks тиков,
		// поэтому таймеры и накопление мерзлоты остаются корректными.
		long delta = Math.max(1, config.general.tickIntervalTicks);
		switch (phase) {
			case BOSS -> tickBoss(server, config, delta);
			case SHOCK -> tickShock(server, config, delta);
			case FROST -> tickFrost(server, config, delta);
			case CUTSCENE -> CutsceneController.tick(server, config, delta);
			default -> {
			}
		}
	}

	/**
	 * Босса нельзя увести в лодке или вагонетке: если его туда посадили,
	 * сразу высаживаем. Проверка идёт каждый тик, независимо от tickIntervalTicks.
	 */
	private static void preventBossVehicle() {
		if (boss == null || boss.isRemoved()) {
			return;
		}
		if (boss.isPassenger() || boss.getVehicle() != null) {
			boss.stopRiding();
			boss.setDeltaMovement(Vec3.ZERO);
			boss.hurtMarked = true;
		}
	}

	// ------------------------------------------------------------------
	// Фаза босса
	// ------------------------------------------------------------------

	private static void tickBoss(MinecraftServer server, ModConfig config, long delta) {
		phaseTick += delta;
		if (!bossAlive()) {
			// Босса убили — это победа игроков, а не повод бесконечно респавнить
			// его. Смерть запускает ударную волну и событие идёт дальше.
			if (boss != null) {
				broadcast(server, config.boss.defeatMessage);
			}
			startShock(server);
			return;
		}
		boss.removeEffect(MobEffects.LEVITATION);
		boss.removeEffect(MobEffects.INVISIBILITY);
		if (!(boss.level() instanceof ServerLevel level)) {
			return;
		}

		// Появление: босс висит в воздухе, вниз идёт ледяной луч, вокруг кружит метель.
		if (spawnIntroTicksLeft > 0) {
			tickSpawnIntro(server, config, level, delta);
			return;
		}

		// После интро босс ещё падает с «висячей» высоты: ждём касания земли,
		// и только потом включаем атаки и удар приземления.
		if (spawnLandingPending) {
			tickBossAura(server, config, level);
			boolean landed = boss.onGround() || boss.isInWater();
			if (!landed && boss.getY() < origin.y - 8.0) {
				// Босс провалился в пещеру/пустоту и не долетит до игроков —
				// поднимаем его на поверхность, чтобы бой не шёл под землёй.
				BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
						BlockPos.containing(origin));
				boss.snapTo(top.getX() + 0.5, top.getY(), top.getZ() + 0.5,
						boss.getYRot(), boss.getXRot());
				boss.setDeltaMovement(Vec3.ZERO);
				boss.hurtMarked = true;
				landed = true;
			}
			if (!landed) {
				return;
			}
			spawnLandingPending = false;
			spawnLandingBurst(server, config, level);
		}

		// Страховка от падения в пустоту или глубокую пещеру: босс не должен
		// бесконечно падать (урон от пустоты ему заблокирован).
		if (boss.getY() < origin.y - 24.0) {
			BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
					BlockPos.containing(origin));
			boss.snapTo(top.getX() + 0.5, top.getY(), top.getZ() + 0.5,
					boss.getYRot(), boss.getXRot());
			boss.setDeltaMovement(Vec3.ZERO);
			boss.hurtMarked = true;
		}

		// Если все участники уже мертвы, событие не должно зависать в фазе босса.
		if (!PARTICIPANTS.isEmpty() && livingCount() == 0) {
			startShock(server);
			return;
		}

		tickBossAura(server, config, level);
		updateBossBar();

		// Переход между фазами по здоровью: рёв, удар, короткая неуязвимость.
		updatePhase(server, config, level);
		if (transitionTicksLeft > 0) {
			tickPhaseTransition(config, level, delta);
			return;
		}

		// На низком здоровье босс больше не сдерживается и выпускает волну сам.
		// Это страховка от «добивания» и одновременно финальная фаза боя.
		if (config.boss.autoShockHealthPercent > 0.0
				&& boss.getHealth() <= boss.getMaxHealth()
						* (config.boss.autoShockHealthPercent / 100.0)) {
			broadcast(server, config.boss.lowHealthShockMessage);
			startShock(server);
			return;
		}

		// «Ледопад» живёт своей жизнью: зоны тикают и без остановки босса.
		tickFrostfallZones(server, config, level, delta);

		// Активные приёмы (ступа, рывок, снежный шаг, восстановление).
		boolean busy = tickAbilities(server, config, level, delta);

		// Реактивный перехват воздушной угрозы: не ждём очереди цикла спецприёмов,
		// если игрок подлетает на элитре или прыгает с булавой над боссом.
		if (config.boss.antiAirEnabled && antiAirTicksLeft == 0 && antiAirTotalTicks == 0
				&& antiAirReactCooldown <= 0
				&& hasUrgentAirThreat(level, boss.position(), config.boss.antiAirRadius)) {
			startAntiAir(config, level, true);
			busy = isBusy();
		}

		if (!busy && config.boss.specialEnabled && specialCooldown <= 0) {
			startNextSpecial(server, config, level);
			busy = isBusy();
		}

		// «Снежный шаг»: игрок подошёл вплотную — босс растворяется в метели.
		if (!busy && blinkTicksLeft <= 0 && config.boss.blinkEnabled && blinkCooldown <= 0
				&& tryStartBlink(config, level)) {
			busy = isBusy();
		}

		if (specialCooldown > 0) {
			specialCooldown = Math.max(0, specialCooldown - (int) delta);
		}
		if (blinkCooldown > 0) {
			blinkCooldown = Math.max(0, blinkCooldown - (int) delta);
		}

		if (!busy) {
			if (boss.tickCount % 5 == 0) {
				updateBossMovement(server, config, level);
			}
			int interval = effectiveAttackInterval(config);
			attackCooldown -= (int) delta;
			if (attackCooldown <= 0) {
				attackCooldown = interval;
				attackCharging = false;
				throwSnowballs(config, level);
			} else if (!attackCharging && config.boss.attackWindupTicks > 0
					&& attackCooldown <= config.boss.attackWindupTicks) {
				attackCharging = true;
				beginAttackWindup(config, level);
			}
			if (attackCharging && config.boss.attackWindupTicks > 0) {
				tickAttackWindup(config, level);
			}
		} else {
			attackCharging = false;
		}

		// В третьей фазе небо отвечает на ярость босса: визуальные молнии.
		if (currentPhase >= 3 && config.boss.phase3Lightning) {
			tickPhase3Lightning(config, level, delta);
		}

		// Авто-волна по таймеру отключена по умолчанию; волна по здоровью — выше.
		if (config.boss.autoShockDelayTicks > 0L && phaseTick >= config.boss.autoShockDelayTicks) {
			startShock(server);
		}
	}

	/**
	 * Многоступенчатое появление: знамение и закручивание метели, спуск с неба
	 * под ледяным лучом с молниями и тряской, затем срыв вниз и удар при
	 * приземлении. В это время босс неуязвим и не атакует.
	 */
	private static void tickSpawnIntro(MinecraftServer server, ModConfig config, ServerLevel level, long delta) {
		ModConfig.Boss settings = config.boss;
		long total = Math.max(1L, settings.spawnIntroTicks);
		spawnIntroTicksLeft = (int) Math.max(0L, spawnIntroTicksLeft - delta);
		double progress = Math.max(0.0, Math.min(1.0, 1.0 - spawnIntroTicksLeft / (double) total));
		double eased = progress * progress * (3.0 - 2.0 * progress);
		// Сначала босс едва срывается с верхней точки, к концу — стремительно падает.
		double descent = progress < 0.3
				? 0.12 * (progress / 0.3)
				: 0.12 + 0.88 * Math.pow((progress - 0.3) / 0.7, 1.55);
		double y = origin.y + settings.spawnHeight
				- (settings.spawnHeight - settings.spawnHoverHeight) * descent;

		boss.setNoGravity(true);
		boss.setPos(origin.x, y, origin.z);
		boss.setDeltaMovement(Vec3.ZERO);
		boss.hurtMarked = true;

		// Босс «собирается» из метели: растёт от маленького силуэта до полного размера.
		if (phaseTick % 2L == 0L || spawnIntroTicksLeft <= 0) {
			double grow = progress >= 0.82 ? 1.0 : 0.35 + 0.65 * (eased / 0.82);
			setAttribute(boss, Attributes.SCALE, Math.max(0.25, settings.scale * Math.min(1.0, grow)));
			boss.refreshDimensions();
		}

		ParticleOptions particle = Fx.particle(settings.spawnParticle, ParticleTypes.SNOWFLAKE);
		Vec3 center = new Vec3(origin.x, y + Math.max(0.6, boss.getBbHeight() * 0.5), origin.z);

		if (phaseTick % 2L == 0L) {
			spawnBeam(level, y, settings);
		}
		if (phaseTick % 3L == 0L) {
			Fx.ring(level, center, 2.2 + 0.6 * Math.sin(progress * Math.PI), 14, particle, 0.02);
			Fx.particles(level, center, ParticleTypes.WHITE_ASH, 5, 1.1, 0.02);
		}

		if (progress < 0.3) {
			// Знамение: над ареной закручивается воронка из туч и пепла.
			double gather = 1.0 - progress / 0.3;
			if (phaseTick % 2L == 0L) {
				double radius = 2.0 + 6.0 * gather;
				Fx.ring(level, new Vec3(center.x, center.y + 1.2, center.z), radius, 26,
						ParticleTypes.CLOUD, 0.0);
				Fx.ring(level, new Vec3(origin.x, origin.y + 0.2, origin.z), 4.5, 30,
						ParticleTypes.WHITE_ASH, 0.01);
			}
			if (phaseTick <= delta) {
				Fx.sound(level, center, SoundEvents.ENDER_DRAGON_GROWL, SoundSource.HOSTILE, 1.5f, 0.55f);
				Fx.sound(level, center, SoundEvents.BREEZE_INHALE, SoundSource.HOSTILE, 1.5f, 0.55f);
				Fx.sound(level, center, SoundEvents.CONDUIT_AMBIENT_SHORT, SoundSource.HOSTILE, 1.2f, 0.5f);
			}
		}

		// Молнии бьют по арене, пока босс спускается.
		if (settings.spawnLightning && settings.spawnLightningCount > 0) {
			while (introStrikesDone < settings.spawnLightningCount
					&& progress >= 0.22 + 0.7 * introStrikesDone / settings.spawnLightningCount) {
				introStrike(level, settings, 4.0, 10.0);
				introStrikesDone++;
			}
		}

		// Нарастающая тряска камеры по мере спуска.
		if (progress > 0.25 && progress < 0.97 && phaseTick % 6L == 0L) {
			float radius = (float) (2.0 + 4.0 * Math.sin(progress * Math.PI));
			Fx.shake(level, boss.position().add(0.0, 1.0, 0.0), radius, ParticleTypes.EXPLOSION);
		}

		if (!introRoarPlayed && progress >= 0.72) {
			introRoarPlayed = true;
			Fx.sound(level, center, SoundEvents.WARDEN_ROAR, SoundSource.HOSTILE, 1.8f, 0.6f);
			Fx.sound(level, center, SoundEvents.RAVAGER_ROAR, SoundSource.HOSTILE, 1.4f, 0.55f);
			Fx.shake(level, center, 7.0f, ParticleTypes.EXPLOSION);
			Fx.ring(level, center, 4.5, 30, particle, 0.08);
		}

		if (bar != null) {
			bar.setProgress((float) Math.max(0.0, Math.min(1.0, progress)));
		}
		if (!spawnTitleShown && phaseTick >= settings.spawnTitleDelayTicks) {
			spawnTitleShown = true;
			showTitle(server, settings.spawnTitle, settings.spawnSubtitle,
					settings.spawnTitleFadeIn, settings.spawnTitleStay, settings.spawnTitleFadeOut);
		}

		if (spawnIntroTicksLeft <= 0) {
			setAttribute(boss, Attributes.SCALE, settings.scale);
			boss.refreshDimensions();
			boss.setNoGravity(false);
			boss.setDeltaMovement(0.0, -0.25, 0.0);
			boss.hurtMarked = true;
			attackCooldown = settings.attackIntervalTicks;
			attackCharging = false;
			spawnLandingPending = true;
			if (bar != null) {
				bar.setProgress(1.0f);
			}
			Fx.sound(level, boss.position(), SoundEvents.BREEZE_CHARGE, SoundSource.HOSTILE, 1.6f, 0.5f);
			Fx.sound(level, boss.position(), SoundEvents.BREEZE_SHOOT, SoundSource.HOSTILE, 1.4f, 0.45f);
		}
	}

	/** Одна визуальная молния интро со вспышкой, громом и тряской. */
	private static void introStrike(ServerLevel level, ModConfig.Boss settings, double minRadius, double maxRadius) {
		double angle = level.random.nextDouble() * Math.PI * 2.0;
		double dist = minRadius + level.random.nextDouble() * (maxRadius - minRadius);
		double x = origin.x + Math.cos(angle) * dist;
		double z = origin.z + Math.sin(angle) * dist;
		double y = findGroundY(level, x, origin.y + 2.0, z, 4, 10);
		Vec3 strike = new Vec3(x, y, z);
		Fx.lightning(level, strike);
		Fx.shake(level, strike.add(0.0, 0.5, 0.0), 4.0f, ParticleTypes.EXPLOSION);
		Fx.particles(level, strike.add(0.0, 0.2, 0.0), ParticleTypes.ELECTRIC_SPARK, 16, 0.9, 0.12);
		Fx.particles(level, strike.add(0.0, 0.2, 0.0),
				Fx.particle(settings.spawnParticle, ParticleTypes.SNOWFLAKE), 18, 1.0, 0.08);
		Fx.sound(level, strike, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER,
				1.3f, 0.7f + level.random.nextFloat() * 0.3f);
		Fx.sound(level, strike, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.WEATHER,
				1.0f, 0.8f + level.random.nextFloat() * 0.3f);
	}

	/** Вспышка, молнии и ударная волна в момент, когда босс реально коснулся земли. */
	private static void spawnLandingBurst(MinecraftServer server, ModConfig config, ServerLevel level) {
		ModConfig.Boss settings = config.boss;
		Vec3 base = boss.position();
		Vec3 at = base.add(0.0, 0.6, 0.0);
		ParticleOptions particle = Fx.particle(settings.spawnParticle, ParticleTypes.SNOWFLAKE);
		if (settings.spawnLightning) {
			Fx.lightning(level, base);
		}
		Fx.particles(level, at, ParticleTypes.EXPLOSION_EMITTER, 2, 0.5, 0.0);
		Fx.particles(level, at, ParticleTypes.SONIC_BOOM, 1, 0.0, 0.0);
		Fx.particles(level, at, ParticleTypes.GUST_EMITTER_LARGE, 1, 0.0, 0.0);
		Fx.particles(level, at, particle, settings.spawnParticleCount * 2, 2.6, 0.16);
		Fx.particles(level, at, ParticleTypes.WHITE_ASH, 90, 2.4, 0.12);
		Fx.particles(level, at, ParticleTypes.CLOUD, 40, 2.0, 0.04);
		Fx.particles(level, at, ParticleTypes.SNOWFLAKE, 60, 2.2, 0.14);
		for (double r : new double[]{2.5, 4.5, 7.0}) {
			Fx.ring(level, new Vec3(base.x, base.y + 0.15, base.z), r, 36, particle, 0.05);
		}
		Fx.shake(level, at, 9.0f, ParticleTypes.EXPLOSION);
		Fx.sound(level, at, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.6f, 0.55f);
		Fx.sound(level, at, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER, 1.7f, 0.7f);
		Fx.sound(level, at, SoundEvents.WARDEN_ROAR, SoundSource.HOSTILE, 1.4f, 0.55f);
		Fx.sound(level, at, SoundEvents.GLASS_BREAK, SoundSource.HOSTILE, 2.2f, 0.45f);
		Fx.sound(level, at, SoundEvents.SNOW_GOLEM_HURT, SoundSource.HOSTILE, 1.4f, 0.55f);
		// Несколько молний вокруг места приземления.
		int bolts = settings.spawnLightning ? Math.min(4, Math.max(2, settings.spawnLightningCount / 2)) : 0;
		for (int i = 0; i < bolts; i++) {
			introStrike(level, settings, 3.0, 8.0);
		}
		if (settings.spawnKnockback > 0.0) {
			double pushRadius = 12.0;
			for (ServerPlayer player : level.players()) {
				if (!isAttackable(player)) {
					continue;
				}
				double distance = Math.sqrt(player.distanceToSqr(base));
				if (distance > pushRadius) {
					continue;
				}
				double strength = settings.spawnKnockback * Math.max(0.25, 1.0 - distance / (pushRadius + 2.0));
				pushAwayFrom(player, base, strength);
			}
		}
		landingCenter = base;
		landingAftermathTicks = 100;
		broadcast(server, settings.spawnLandingMessage);
	}

	private static void spawnBeam(ServerLevel level, double topY, ModConfig.Boss settings) {
		ParticleOptions particle = Fx.particle(settings.spawnParticle, ParticleTypes.SNOWFLAKE);
		double bottom = origin.y + 0.2;
		for (double y = bottom; y <= topY; y += 1.1) {
			Fx.particles(level, new Vec3(origin.x, y, origin.z), particle, 2, 0.18, 0.01);
		}
		Fx.ring(level, new Vec3(origin.x, bottom, origin.z), 3.0, 24, particle, 0.01);
		Fx.particles(level, new Vec3(origin.x, bottom + 0.1, origin.z),
				ParticleTypes.CLOUD, 4, 1.2, 0.01);
	}

	private static void tickBossAura(MinecraftServer server, ModConfig config, ServerLevel level) {
		ModConfig.Boss settings = config.boss;
		Vec3 center = boss.position().add(0.0, Math.max(0.8, boss.getBbHeight() * 0.5), 0.0);
		int phaseBoost = Math.max(0, currentPhase - 1);
		int interval = Math.max(1, settings.auraIntervalTicks);
		if (boss.tickCount % interval == 0) {
			ParticleOptions particle = Fx.particle(settings.auraParticle, ParticleTypes.SNOWFLAKE);
			int points = Math.max(4, settings.auraParticleCount) + phaseBoost * 4;
			Fx.ring(level, center, 1.9 + 0.35 * phaseBoost, points, particle, 0.03);
			Fx.ring(level, boss.position().add(0.0, 0.15, 0.0), 2.6 + 0.5 * phaseBoost,
					points + 4, ParticleTypes.WHITE_ASH, 0.015);
			Fx.particles(level, center, ParticleTypes.SNOWFLAKE, 4 + phaseBoost * 2, 0.7, 0.02);
			Fx.particles(level, boss.position().add(0.0, 0.15, 0.0),
					ParticleTypes.CLOUD, 2, 0.5, 0.01);
			if (phaseBoost > 0) {
				// Ледяные искры на орбите вокруг босса: чем выше фаза, тем их больше.
				int orbitCount = 2 + phaseBoost;
				double orbitY = center.y + 0.6 * Math.sin(boss.tickCount * 0.15);
				double baseAngle = boss.tickCount * 0.25;
				ParticleOptions spark = phaseBoost >= 2 ? ParticleTypes.ELECTRIC_SPARK : ParticleTypes.END_ROD;
				for (int i = 0; i < orbitCount; i++) {
					double a = baseAngle + Math.PI * 2.0 * i / orbitCount;
					double r = 1.3 + 0.3 * phaseBoost + 0.2 * Math.sin(baseAngle + i);
					Fx.particles(level,
							new Vec3(center.x + Math.cos(a) * r, orbitY, center.z + Math.sin(a) * r),
							spark, 1, 0.02, 0.0);
				}
			}
		}

		Vec3 position = boss.position();
		if (lastBossPosition.lengthSqr() > 0.0
				&& position.distanceToSqr(lastBossPosition) > 0.04) {
			Fx.particles(level, lastBossPosition.add(0.0, 0.5, 0.0),
					ParticleTypes.SNOWFLAKE, 3 + phaseBoost, 0.25, 0.02);
			Fx.particles(level, lastBossPosition.add(0.0, 0.15, 0.0),
					ParticleTypes.CLOUD, 1, 0.2, 0.0);
		}
		lastBossPosition = position;

		// После приземления по арене ещё расходятся остаточные волны.
		if (landingAftermathTicks > 0) {
			landingAftermathTicks--;
			double fade = landingAftermathTicks / 100.0;
			ParticleOptions dust = Fx.particle(settings.spawnParticle, ParticleTypes.SNOWFLAKE);
			Vec3 ground = new Vec3(landingCenter.x, landingCenter.y + 0.12, landingCenter.z);
			double radius = 2.5 + (1.0 - fade) * 9.0;
			Fx.ring(level, ground, radius, 30, dust, 0.01);
			Fx.particles(level, ground.add(0.0, 0.3, 0.0), ParticleTypes.WHITE_ASH, 3, 2.6, 0.02);
			if (landingAftermathTicks % 12 == 0) {
				Fx.shake(level, landingCenter.add(0.0, 0.5, 0.0),
						(float) (1.5 + 3.0 * fade), ParticleTypes.EXPLOSION);
			}
		}

		if (ambientSoundCooldown-- <= 0) {
			ambientSoundCooldown = currentPhase >= 3 ? 34 : currentPhase == 2 ? 50 : 70;
			float pitch = currentPhase >= 3 ? 0.45f : currentPhase == 2 ? 0.55f : 0.65f;
			Fx.sound(level, position, SoundEvents.SNOW_GOLEM_AMBIENT,
					SoundSource.HOSTILE, 0.7f + 0.15f * phaseBoost, pitch);
			if (currentPhase == 2) {
				Fx.sound(level, position, SoundEvents.BREEZE_WHIRL, SoundSource.HOSTILE, 0.55f, 0.6f);
			} else if (currentPhase >= 3) {
				Fx.sound(level, position, SoundEvents.WARDEN_HEARTBEAT, SoundSource.HOSTILE, 0.9f, 0.7f);
				if (level.random.nextInt(3) == 0) {
					Fx.sound(level, position, SoundEvents.ENDER_DRAGON_GROWL,
							SoundSource.HOSTILE, 0.65f, 0.6f);
				}
			}
		}
	}

	/** Короткий замах: снег стягивается к боссу. Actionbar при этом не спамим. */
	private static void beginAttackWindup(ModConfig config, ServerLevel level) {
		if (boss == null) {
			return;
		}
		Vec3 head = boss.position().add(0.0, Math.max(1.0, boss.getBbHeight() * 0.8), 0.0);
		Fx.sound(level, head, SoundEvents.SNOW_GOLEM_AMBIENT, SoundSource.HOSTILE, 0.9f, 0.7f);
		Fx.particles(level, head,
				Fx.particle(config.boss.attackWindupParticle, ParticleTypes.SNOWFLAKE),
				10, 0.4, 0.02);
	}

	private static void tickAttackWindup(ModConfig config, ServerLevel level) {
		if (boss == null || config.boss.attackWindupTicks <= 0) {
			return;
		}
		double progress = 1.0 - Math.max(0, attackCooldown) / (double) config.boss.attackWindupTicks;
		progress = Math.max(0.0, Math.min(1.0, progress));
		// Кольцо сжимается к «рукам» босса: это замах, а не зона мгновенного урона.
		double radius = 2.4 - 1.6 * progress;
		Vec3 head = boss.position().add(0.0, Math.max(1.0, boss.getBbHeight() * 0.75), 0.0);
		ParticleOptions particle = Fx.particle(config.boss.attackWindupParticle, ParticleTypes.SNOWFLAKE);
		Fx.ring(level, head, Math.max(0.4, radius),
				Math.max(6, config.boss.attackWindupParticleCount), particle, 0.0);
	}

	/**
	 * Босс бьёт как обычный снеговик — снежками. Снаряд летит по дуге, его можно
	 * отбить или переиграть позиционно, а урон проходит только при попадании.
	 * Стреляет только по тем, кого видит: сквозь стены босс не читерит.
	 */
	private static void throwSnowballs(ModConfig config, ServerLevel level) {
		if (boss == null) {
			return;
		}
		Vec3 center = boss.position();
		double radiusSq = config.boss.attackRadius * config.boss.attackRadius;
		boolean thrown = false;
		int extra = extraVolleyForPhase(config);
		double spread = Math.max(0.0, config.boss.volleySpreadRadians);
		for (ServerPlayer player : level.players()) {
			if (!isAttackable(player)) {
				continue;
			}
			if (player.distanceToSqr(center) > radiusSq || !boss.hasLineOfSight(player)) {
				continue;
			}
			// Основной снежок — наводящийся, веерные — прямые, с разворотом.
			throwSnowballAt(config, level, player, 0.0, true);
			for (int i = 1; i <= extra; i++) {
				int step = (i + 1) / 2;
				double offset = spread * step * (i % 2 == 1 ? 1.0 : -1.0);
				throwSnowballAt(config, level, player, offset, false);
			}
			thrown = true;
		}
		if (thrown) {
			Vec3 head = center.add(0.0, Math.max(1.0, boss.getBbHeight() * 0.8), 0.0);
			Fx.sound(level, head, SoundEvents.SNOW_GOLEM_SHOOT, SoundSource.HOSTILE,
					1.2f + 0.1f * (currentPhase - 1), currentPhase >= 3 ? 0.7f : 0.8f);
		}
	}

	private static void throwSnowballAt(ModConfig config, ServerLevel level, ServerPlayer target,
										double angleOffset, boolean homing) {
		if (boss == null) {
			return;
		}
		BossSnowball snowball = new BossSnowball(level, boss, config.boss.attackDamage,
				target.getUUID(), homing);
		Vec3 start = boss.position().add(0.0, Math.max(1.0, boss.getBbHeight() * 0.7), 0.0);
		snowball.setPos(start.x, start.y, start.z);

		// Ведём огонь с упреждением: снежок быстрый, но не мгновенный.
		double speed = Math.max(0.5, config.boss.snowballSpeed);
		double dx = target.getX() - start.x;
		double dz = target.getZ() - start.z;
		Vec3 velocity = target.getDeltaMovement();
		double travel = Math.sqrt(dx * dx + dz * dz) / speed;
		for (int i = 0; i < 2; i++) {
			double px = dx + velocity.x * travel;
			double pz = dz + velocity.z * travel;
			travel = Math.sqrt(px * px + pz * pz) / speed;
		}
		dx += velocity.x * travel;
		dz += velocity.z * travel;

		if (angleOffset != 0.0) {
			double cos = Math.cos(angleOffset);
			double sin = Math.sin(angleOffset);
			double rx = dx * cos - dz * sin;
			double rz = dx * sin + dz * cos;
			dx = rx;
			dz = rz;
		}

		// Целимся в корпус и компенсируем просадку от гравитации.
		double dy = target.getY() + target.getBbHeight() * 0.6 - start.y;
		double drop = 0.5 * 0.03 * travel * travel;
		snowball.shoot(dx, dy + drop, dz, (float) speed, config.boss.snowballInaccuracy);
		level.addFreshEntity(snowball);
	}

	private static void applySnowballHit(ServerPlayer player, float damage, ServerLevel level,
										 Snowball snowball) {
		ModConfig.Boss settings = ModConfig.get().boss;
		ItemStack shield = player.getItemBlockingWith();
		boolean shieldBlocked = shield != null && !shield.isEmpty() && isShieldBlocking(player, snowball);
		hitPlayer(player, damage, level, snowball);
		if (shieldBlocked) {
			// Щит поглотил урон, но не выдержал: ломаем его и отправляем на перезарядку.
			if (settings.snowballBreaksShield) {
				breakShield(player, shield, settings, level);
			} else {
				Fx.particles(level, player.position().add(0.0, 1.2, 0.0),
						ParticleTypes.ITEM_SNOWBALL, 8, 0.35, 0.05);
			}
			return;
		}
		if (settings.attackSlowTicks > 0) {
			applySlow(player, settings.attackSlowTicks, 0);
		}
		breakArmor(player, damage, settings);
		Vec3 at = player.position().add(0.0, 1.0, 0.0);
		Fx.particles(level, at, Fx.particle(settings.attackParticle, ParticleTypes.SNOWFLAKE),
				settings.attackParticleCount, 0.4, 0.06);
		Fx.particles(level, at, ParticleTypes.WHITE_ASH, 8, 0.35, 0.04);
		Fx.particles(level, at, ParticleTypes.ITEM_SNOWBALL, 10, 0.3, 0.06);
		Fx.ring(level, player.position().add(0.0, 0.2, 0.0), 0.9, 10,
				Fx.particle(settings.attackParticle, ParticleTypes.SNOWFLAKE), 0.02);
		Fx.sound(level, at, Fx.sound(settings.attackSound, SoundEvents.SNOW_GOLEM_HURT),
				SoundSource.HOSTILE, settings.attackSoundVolume, settings.attackSoundPitch);
		Fx.sound(level, at, SoundEvents.PLAYER_HURT_FREEZE,
				SoundSource.PLAYERS, 0.8f, 1.15f);
	}

	/**
	 * Дополнительный износ брони от снежка босса. Сила задаётся boss.armorBreakStrength:
	 * 1.0 — как обычный урон, больше — быстрее ломает броню, 0 — не изнашивает.
	 */
	private static void breakArmor(ServerPlayer player, float damage, ModConfig.Boss settings) {
		double strength = settings.armorBreakStrength;
		if (strength <= 0.0) {
			return;
		}
		int extra = (int) Math.max(1.0, Math.round(Math.max(1.0f, damage) * 0.25 * strength));
		for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST,
				EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
			ItemStack stack = player.getItemBySlot(slot);
			if (!stack.isEmpty() && stack.isDamageableItem()) {
				stack.hurtAndBreak(extra, player, slot);
			}
		}
	}

	/** Щит считается поднятым навстречу снаряду, если тот летит в пределах ±90° от взгляда. */
	private static boolean isShieldBlocking(ServerPlayer player, Entity projectile) {
		if (projectile == null) {
			return true;
		}
		double dx = projectile.getX() - player.getX();
		double dz = projectile.getZ() - player.getZ();
		double distance = Math.hypot(dx, dz);
		if (distance < 0.01) {
			return true;
		}
		Vec3 view = player.calculateViewVector(0.0f, player.getYHeadRot());
		double viewLength = Math.hypot(view.x, view.z);
		if (viewLength < 1.0E-4) {
			return true;
		}
		return (view.x * dx + view.z * dz) / (viewLength * distance) >= 0.0;
	}

	/** Ломает щит: снимает блок, отправляет щит на перезарядку и разбрасывает осколки. */
	private static void breakShield(ServerPlayer player, ItemStack shield, ModConfig.Boss settings,
									ServerLevel level) {
		if (shield == null || shield.isEmpty()) {
			return;
		}
		int ticks = Math.max(20, settings.snowballShieldBreakTicks);
		player.stopUsingItem();
		player.getCooldowns().addCooldown(shield, ticks);
		Vec3 at = player.position().add(0.0, 1.2, 0.0);
		Fx.sound(level, at, SoundEvents.SHIELD_BREAK.value(), SoundSource.PLAYERS, 1.4f, 0.9f);
		Fx.particles(level, at, ParticleTypes.CRIT, 18, 0.55, 0.14);
		Fx.particles(level, at, ParticleTypes.ELECTRIC_SPARK, 12, 0.5, 0.08);
		Fx.particles(level, at, ParticleTypes.ITEM_SNOWBALL, 12, 0.45, 0.08);
		Fx.ring(level, player.position().add(0.0, 0.2, 0.0), 1.1, 12,
				ParticleTypes.ELECTRIC_SPARK, 0.03);
	}

	// ------------------------------------------------------------------
	// Фазы боя и спецприёмы
	// ------------------------------------------------------------------

	private static int specialCooldownForPhase(ModConfig config) {
		return currentPhase >= 3 ? config.boss.specialCooldownPhase3
				: currentPhase == 2 ? config.boss.specialCooldownPhase2 : config.boss.specialCooldownPhase1;
	}

	private static int extraVolleyForPhase(ModConfig config) {
		return currentPhase >= 3 ? config.boss.phase3VolleyExtra
				: currentPhase == 2 ? config.boss.phase2VolleyExtra : 0;
	}

	private static int effectiveAttackInterval(ModConfig config) {
		double multiplier = currentPhase >= 3 ? config.boss.phase3AttackIntervalMultiplier
				: currentPhase == 2 ? config.boss.phase2AttackIntervalMultiplier : 1.0;
		return Math.max(4, (int) Math.round(config.boss.attackIntervalTicks * Math.max(0.2, multiplier)));
	}

	/** Проверяет пороги здоровья и запускает переход к следующей фазе. */
	private static void updatePhase(MinecraftServer server, ModConfig config, ServerLevel level) {
		if (boss == null || transitionTicksLeft > 0 || spawnLandingPending) {
			return;
		}
		float max = boss.getMaxHealth();
		if (max <= 0.0f) {
			return;
		}
		double percent = boss.getHealth() / (double) max * 100.0;
		if (currentPhase == 1 && config.boss.phase2HealthPercent > 0.0
				&& percent <= config.boss.phase2HealthPercent) {
			beginPhaseTransition(server, config, level, 2);
		} else if (currentPhase == 2 && config.boss.phase3HealthPercent > 0.0
				&& percent <= config.boss.phase3HealthPercent) {
			beginPhaseTransition(server, config, level, 3);
		}
	}

	/**
	 * Переход фазы: босс на миг становится неуязвимым, издаёт рёв, меняет
	 * скорость, заголовок и цвет полосы, а по арене расходится ударная волна.
	 */
	private static void beginPhaseTransition(MinecraftServer server, ModConfig config, ServerLevel level, int newPhase) {
		if (boss == null) {
			return;
		}
		ModConfig.Boss settings = config.boss;
		cancelAbilities();
		currentPhase = newPhase;
		transitionTotalTicks = Math.max(5, settings.phaseTransitionTicks);
		transitionTicksLeft = transitionTotalTicks;
		specialCooldown = Math.max(specialCooldown, transitionTotalTicks + 15);
		attackCooldown = Math.max(attackCooldown, transitionTotalTicks + 15);
		blinkCooldown = Math.max(blinkCooldown, 40);
		attackCharging = false;

		double speedMultiplier = newPhase >= 3 ? settings.phase3SpeedMultiplier : settings.phase2SpeedMultiplier;
		setAttribute(boss, Attributes.MOVEMENT_SPEED, settings.movementSpeed * speedMultiplier);
		if (settings.enrageGlow) {
			boss.setGlowingTag(true);
		}
		applyPhaseBar(settings);

		if (newPhase == 2) {
			broadcast(server, settings.phase2Message);
			showTitle(server, settings.phase2Title, settings.phase2Subtitle, 6, 34, 12);
		} else {
			broadcast(server, settings.phase3Message);
			showTitle(server, settings.phase3Title, settings.phase3Subtitle, 6, 34, 12);
		}

		Vec3 base = boss.position();
		Vec3 at = base.add(0.0, Math.max(1.0, boss.getBbHeight() * 0.5), 0.0);
		Vec3 ground = new Vec3(base.x, base.y + 0.15, base.z);
		ParticleOptions particle = Fx.particle(settings.shockParticle, ParticleTypes.SNOWFLAKE);
		ParticleOptions accent = newPhase >= 3 ? ParticleTypes.SOUL_FIRE_FLAME : ParticleTypes.END_ROD;
		Fx.particles(level, at, ParticleTypes.EXPLOSION_EMITTER, 1, 0.0, 0.0);
		Fx.particles(level, at, ParticleTypes.SONIC_BOOM, 1, 0.0, 0.0);
		Fx.particles(level, at, ParticleTypes.GUST_EMITTER_LARGE, 1, 0.0, 0.0);
		Fx.particles(level, at, ParticleTypes.WHITE_ASH, 80, 2.2, 0.12);
		Fx.particles(level, at, particle, settings.shockParticleCount, 1.6, 0.14);
		Fx.ring(level, at, 2.2, 30, particle, 0.08);
		Fx.ring(level, ground, 4.0, 36, accent, 0.06);
		Fx.shake(level, at, 8.0f, ParticleTypes.EXPLOSION);
		Fx.sound(level, at, SoundEvents.WARDEN_ROAR, SoundSource.HOSTILE, 1.8f, newPhase >= 3 ? 0.55f : 0.7f);
		Fx.sound(level, at, SoundEvents.ENDER_DRAGON_GROWL, SoundSource.HOSTILE, 1.8f, newPhase >= 3 ? 0.6f : 0.8f);
		Fx.sound(level, at, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.4f, 0.6f);
		Fx.sound(level, at, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE, 1.0f, newPhase >= 3 ? 1.1f : 0.8f);
		if (newPhase >= 3) {
			Fx.sound(level, at, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER, 2.0f, 0.6f);
		}
		double pushRadius = 6.0;
		for (ServerPlayer player : level.players()) {
			if (isAttackable(player) && player.distanceToSqr(base) <= pushRadius * pushRadius) {
				pushAwayFrom(player, base, 0.55);
			}
		}
	}

	/** Анимация перехода: кольца сходятся к боссу, волна расходится, камера дрожит. */
	private static void tickPhaseTransition(ModConfig config, ServerLevel level, long delta) {
		if (boss == null) {
			transitionTicksLeft = 0;
			return;
		}
		ModConfig.Boss settings = config.boss;
		transitionTicksLeft = Math.max(0, transitionTicksLeft - (int) Math.max(1L, delta));
		int total = Math.max(1, transitionTotalTicks);
		double progress = 1.0 - transitionTicksLeft / (double) total;
		progress = Math.max(0.0, Math.min(1.0, progress));
		Vec3 base = boss.position();
		Vec3 center = base.add(0.0, Math.max(1.0, boss.getBbHeight() * 0.5), 0.0);
		Vec3 ground = new Vec3(base.x, base.y + 0.15, base.z);
		ParticleOptions particle = Fx.particle(settings.shockParticle, ParticleTypes.SNOWFLAKE);
		ParticleOptions accent = currentPhase >= 3 ? ParticleTypes.SOUL_FIRE_FLAME : ParticleTypes.END_ROD;

		Fx.ring(level, center, 0.6 + 5.2 * (1.0 - progress), 26, particle, 0.04);
		Fx.ring(level, ground, 1.8 + 6.5 * progress, 34, accent, 0.05);
		Fx.particles(level, center, ParticleTypes.WHITE_ASH, 8, 0.5 + 1.5 * (1.0 - progress), 0.05);
		Fx.particles(level, center, particle, 6, 0.8, 0.05);
		if (phaseTick % 6L == 0L) {
			float radius = (float) Math.max(2.0, 3.0 + 3.0 * Math.sin(progress * Math.PI));
			Fx.shake(level, center, radius, ParticleTypes.EXPLOSION);
		}

		if (transitionTicksLeft <= 0) {
			if (boss != null) {
				boss.setGlowingTag(settings.enrageGlow && currentPhase >= 3);
				boss.setDeltaMovement(Vec3.ZERO);
				boss.hurtMarked = true;
			}
			Fx.particles(level, center, ParticleTypes.GUST_EMITTER_LARGE, 1, 0.0, 0.0);
			Fx.ring(level, ground, 5.0, 36, particle, 0.08);
			updateBossBar();
		}
	}

	/** Визуальные молнии вокруг босса в третьей фазе. */
	private static void tickPhase3Lightning(ModConfig config, ServerLevel level, long delta) {
		phase3LightningCooldown = Math.max(0, phase3LightningCooldown - (int) Math.max(1L, delta));
		if (phase3LightningCooldown > 0) {
			return;
		}
		phase3LightningCooldown = 45 + level.random.nextInt(40);
		double angle = level.random.nextDouble() * Math.PI * 2.0;
		double dist = 5.0 + level.random.nextDouble() * 9.0;
		double bx = boss != null ? boss.getX() : origin.x;
		double bz = boss != null ? boss.getZ() : origin.z;
		double by = boss != null ? boss.getY() : origin.y;
		double x = bx + Math.cos(angle) * dist;
		double z = bz + Math.sin(angle) * dist;
		double y = findGroundY(level, x, by, z, 4, 12);
		Vec3 strike = new Vec3(x, y, z);
		Fx.lightning(level, strike);
		Fx.shake(level, strike.add(0.0, 0.5, 0.0), 3.2f, ParticleTypes.EXPLOSION);
		Fx.particles(level, strike.add(0.0, 0.2, 0.0), ParticleTypes.ELECTRIC_SPARK, 14, 0.8, 0.12);
		Fx.sound(level, strike, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER,
				1.2f, 0.75f + level.random.nextFloat() * 0.3f);
	}

	private static boolean isBusy() {
		return dashTelegraphLeft > 0 || dashTicksLeft > 0 || novaTicksLeft > 0
				|| blinkTicksLeft > 0 || recoveryTicksLeft > 0
				|| antiAirTicksLeft > 0 || antiAirTotalTicks > 0;
	}

	/**
	 * Тик активных приёмов. Возвращает true, пока босс занят приёмом и не может
	 * двигаться, стрелять снежками или начинать новый спецприём.
	 */
	private static boolean tickAbilities(MinecraftServer server, ModConfig config, ServerLevel level, long delta) {
		ModConfig.Boss settings = config.boss;
		int ticks = (int) Math.max(1L, delta);

		if (dashTelegraphLeft > 0) {
			dashTelegraphLeft -= ticks;
			renderDashTelegraph(level, config);
			if (dashTelegraphLeft <= 0) {
				dashTelegraphLeft = 0;
				beginDash(level, settings);
			}
		} else if (dashTicksLeft > 0) {
			tickDash(level, settings, ticks);
		}

		if (novaTicksLeft > 0) {
			novaTicksLeft -= ticks;
			renderNovaTelegraph(level, config);
			if (novaTicksLeft <= 0) {
				novaTicksLeft = 0;
				triggerNova(config, level);
			}
		} else if (novaWaveTicksLeft > 0) {
			novaWaveTicksLeft -= ticks;
			renderNovaWave(level, config);
		}

		if (blinkTicksLeft > 0) {
			blinkTicksLeft -= ticks;
			renderBlinkTelegraph(level);
			if (blinkTicksLeft <= 0) {
				blinkTicksLeft = 0;
				finishBlink(level);
			}
		}

		if (antiAirTicksLeft > 0) {
			antiAirTicksLeft -= ticks;
			renderAntiAirTelegraph(level, config);
			if (antiAirTicksLeft <= 0) {
				antiAirTicksLeft = 0;
				triggerAntiAir(server, config, level);
			}
		} else if (antiAirTotalTicks > 0) {
			antiAirTotalTicks -= ticks;
			tickAntiAirZone(level, config);
			if (antiAirTotalTicks <= 0) {
				antiAirTotalTicks = 0;
				antiAirTargetId = null;
			}
		}

		if (recoveryTicksLeft > 0) {
			recoveryTicksLeft -= ticks;
			if (recoveryTicksLeft <= 0) {
				recoveryTicksLeft = 0;
				if (boss != null) {
					boss.setNoGravity(false);
					boss.setDeltaMovement(Vec3.ZERO);
					boss.hurtMarked = true;
				}
			} else if (phaseTick % 5L == 0L && boss != null) {
				// «Одышка» после приёма: босс на миг замирает, вокруг вьётся пар.
				Fx.particles(level, boss.position().add(0.0, Math.max(1.0, boss.getBbHeight() * 0.6), 0.0),
						ParticleTypes.CLOUD, 3, 0.5, 0.01);
			}
		}

		return isBusy();
	}

	/** Выбирает следующий приём по циклу текущей фазы; выключенные приёмы пропускаются. */
	private static void startNextSpecial(MinecraftServer server, ModConfig config, ServerLevel level) {
		if (boss == null) {
			return;
		}
		ServerPlayer target = nearestTarget(level, boss.position(), config.boss.aggroRadius);
		if (target == null) {
			specialCooldown = 30;
			return;
		}
		int[] cycle = currentPhase >= 3 ? CYCLE_PHASE3 : currentPhase == 2 ? CYCLE_PHASE2 : CYCLE_PHASE1;
		for (int attempt = 0; attempt < cycle.length; attempt++) {
			int ability = cycle[Math.floorMod(specialCycleIndex, cycle.length)];
			specialCycleIndex++;
			boolean started = switch (ability) {
				case ABILITY_FROSTFALL -> config.boss.frostfallEnabled && startFrostfall(config, level, target);
				case ABILITY_NOVA -> config.boss.novaEnabled && startNova(config, level);
				case ABILITY_DASH -> config.boss.dashEnabled && startDash(config, level, target);
				case ABILITY_ANTIAIR -> config.boss.antiAirEnabled && startAntiAir(config, level);
				default -> false;
			};
			if (started) {
				specialCooldown = specialCooldownForPhase(config);
				return;
			}
		}
		specialCooldown = 30;
	}

	// --- «Ледопад» ---

	private static final class FrostfallZone {
		private final double x;
		private final double y;
		private final double z;
		private final double radius;
		private final int totalTicks;
		private int ticksLeft;

		private FrostfallZone(double x, double y, double z, double radius, int ticks) {
			this.x = x;
			this.y = y;
			this.z = z;
			this.radius = radius;
			this.totalTicks = Math.max(1, ticks);
			this.ticksLeft = this.totalTicks;
		}
	}

	private static boolean startFrostfall(ModConfig config, ServerLevel level, ServerPlayer target) {
		if (boss == null) {
			return false;
		}
		ModConfig.Boss settings = config.boss;
		int count = Math.min(10, Math.max(1, settings.frostfallZones + 2 * (currentPhase - 1)));
		int telegraph = Math.max(10, settings.frostfallTelegraphTicks);
		double radius = Math.max(1.0, settings.frostfallRadius);

		// Первая зона — под ногами цели с небольшим упреждением по движению.
		Vec3 lead = target.getDeltaMovement().multiply(8.0, 0.0, 8.0);
		double firstX = target.getX() + lead.x;
		double firstZ = target.getZ() + lead.z;
		double firstY = findGroundY(level, firstX, target.getY() + 0.5, firstZ, 1, 6);
		FROSTFALL_ZONES.add(new FrostfallZone(firstX, firstY, firstZ, radius, telegraph));

		// Остальные зоны — вокруг босса, чтобы не давать стоять на месте.
		Vec3 base = boss.position();
		for (int i = 1; i < count; i++) {
			double angle = level.random.nextDouble() * Math.PI * 2.0;
			double dist = 3.0 + level.random.nextDouble() * 9.0;
			double x = base.x + Math.cos(angle) * dist;
			double z = base.z + Math.sin(angle) * dist;
			double y = findGroundY(level, x, base.y + 0.5, z, 1, 8);
			FROSTFALL_ZONES.add(new FrostfallZone(x, y, z, radius, telegraph + level.random.nextInt(10)));
		}

		Vec3 head = base.add(0.0, Math.max(1.0, boss.getBbHeight() * 0.85), 0.0);
		Fx.sound(level, head, SoundEvents.BREEZE_INHALE, SoundSource.HOSTILE, 1.4f, 0.8f);
		Fx.sound(level, head, SoundEvents.SNOW_GOLEM_SHOOT, SoundSource.HOSTILE, 1.2f, 0.6f);
		Fx.particles(level, head, ParticleTypes.SNOWFLAKE, 18, 0.6, 0.06);
		return true;
	}

	/** Тикает все активные зоны «Ледопада»: метки на земле, затем удар. */
	private static void tickFrostfallZones(MinecraftServer server, ModConfig config, ServerLevel level, long delta) {
		if (FROSTFALL_ZONES.isEmpty()) {
			return;
		}
		ModConfig.Boss settings = config.boss;
		ParticleOptions mark = Fx.particle(settings.attackWindupParticle, ParticleTypes.SNOWFLAKE);
		int ticks = (int) Math.max(1L, delta);
		Iterator<FrostfallZone> iterator = FROSTFALL_ZONES.iterator();
		while (iterator.hasNext()) {
			FrostfallZone zone = iterator.next();
			zone.ticksLeft -= ticks;
			if (zone.ticksLeft <= 0) {
				iterator.remove();
				strikeFrostfallZone(config, level, zone);
				continue;
			}
			if (phaseTick % 2L != 0L) {
				continue;
			}
			double fraction = zone.ticksLeft / (double) zone.totalTicks;
			Vec3 ground = new Vec3(zone.x, zone.y + 0.08, zone.z);
			// Внешнее кольцо — граница зоны, внутреннее сжимается как таймер.
			Fx.ring(level, ground, zone.radius, 26, mark, 0.0);
			Fx.ring(level, ground, Math.max(0.25, zone.radius * fraction), 18, ParticleTypes.END_ROD, 0.0);
			// «Осколки» просыпаются сверху, предупреждая о падении.
			for (int i = 0; i < 3; i++) {
				double angle = level.random.nextDouble() * Math.PI * 2.0;
				double r = Math.sqrt(level.random.nextDouble()) * zone.radius;
				double px = zone.x + Math.cos(angle) * r;
				double pz = zone.z + Math.sin(angle) * r;
				double py = zone.y + 3.0 + level.random.nextDouble() * 4.0;
				level.sendParticles(ParticleTypes.SNOWFLAKE, px, py, pz, 1, 0.05, 0.35, 0.05, 0.25);
			}
		}
	}

	private static void strikeFrostfallZone(ModConfig config, ServerLevel level, FrostfallZone zone) {
		ModConfig.Boss settings = config.boss;
		Vec3 ground = new Vec3(zone.x, zone.y + 0.1, zone.z);
		Vec3 top = new Vec3(zone.x, zone.y + 9.0, zone.z);
		ParticleOptions burst = Fx.particle(settings.spawnParticle, ParticleTypes.SNOWFLAKE);
		Vec3 center = ground.add(0.0, 0.4, 0.0);
		Fx.particles(level, center, ParticleTypes.EXPLOSION, 1, 0.0, 0.0);
		Fx.particles(level, center, burst, 30, 1.0, 0.14);
		Fx.particles(level, center, ParticleTypes.ITEM_SNOWBALL, 18, 0.9, 0.1);
		Fx.particles(level, center, ParticleTypes.WHITE_ASH, 26, 1.0, 0.08);
		Fx.particles(level, center, ParticleTypes.CLOUD, 12, 0.9, 0.03);
		Fx.ring(level, ground, zone.radius, 28, burst, 0.06);
		Fx.ring(level, ground, zone.radius * 0.55, 20, ParticleTypes.END_ROD, 0.04);
		Fx.line(level, top, ground.add(0.0, 1.0, 0.0), 22, ParticleTypes.SNOWFLAKE, 0.35);
		Fx.shake(level, center, 3.2f, ParticleTypes.EXPLOSION);
		Fx.sound(level, ground, SoundEvents.GLASS_BREAK, SoundSource.HOSTILE, 1.6f, 0.65f);
		Fx.sound(level, ground, SoundEvents.PLAYER_HURT_FREEZE, SoundSource.HOSTILE, 1.2f, 0.7f);
		for (ServerPlayer player : level.players()) {
			if (!isAttackable(player)) {
				continue;
			}
			double dx = player.getX() - zone.x;
			double dz = player.getZ() - zone.z;
			if (dx * dx + dz * dz > zone.radius * zone.radius) {
				continue;
			}
			if (Math.abs(player.getY() - zone.y) > 4.5) {
				continue;
			}
			damageByMagic(player, settings.frostfallDamage, level);
			applySlow(player, settings.frostfallSlowTicks, 1);
		}
	}

	// --- «Стужа» ---

	private static boolean startNova(ModConfig config, ServerLevel level) {
		if (boss == null) {
			return false;
		}
		ModConfig.Boss settings = config.boss;
		novaCenter = boss.position();
		novaTotalTicks = Math.max(10, settings.novaTelegraphTicks);
		novaTicksLeft = novaTotalTicks;
		novaWaveTicksLeft = 0;
		boss.getNavigation().stop();
		boss.setDeltaMovement(Vec3.ZERO);
		boss.hurtMarked = true;
		Vec3 head = boss.position().add(0.0, Math.max(1.0, boss.getBbHeight() * 0.8), 0.0);
		Fx.sound(level, head, SoundEvents.BREEZE_INHALE, SoundSource.HOSTILE, 1.6f, 0.5f);
		Fx.sound(level, head, SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.HOSTILE, 1.3f, 0.5f);
		Fx.sound(level, head, SoundEvents.WARDEN_HEARTBEAT, SoundSource.HOSTILE, 1.0f, 0.6f);
		return true;
	}

	private static void renderNovaTelegraph(ServerLevel level, ModConfig config) {
		if (boss == null) {
			return;
		}
		ModConfig.Boss settings = config.boss;
		double progress = 1.0 - Math.max(0, novaTicksLeft) / (double) Math.max(1, novaTotalTicks);
		progress = Math.max(0.0, Math.min(1.0, progress));
		ParticleOptions particle = Fx.particle(settings.shockParticle, ParticleTypes.SNOWFLAKE);
		Vec3 ground = new Vec3(novaCenter.x, novaCenter.y + 0.15, novaCenter.z);
		// Внешнее кольцо — опасная зона, внутреннее сжимается к центру как таймер.
		Fx.ring(level, ground, settings.novaRadius, 40, particle, 0.0);
		double inner = Math.max(0.5, settings.novaRadius * (1.0 - progress * 0.9));
		Fx.ring(level, ground, inner, 28, ParticleTypes.END_ROD, 0.0);
		Vec3 center = novaCenter.add(0.0, Math.max(1.0, boss.getBbHeight() * 0.5), 0.0);
		Fx.ring(level, center, 2.8 - 1.8 * progress, 18, ParticleTypes.SNOWFLAKE, 0.02);
		Fx.particles(level, center, ParticleTypes.WHITE_ASH, 5, 0.7, 0.02);
	}

	private static void triggerNova(ModConfig config, ServerLevel level) {
		if (boss == null) {
			return;
		}
		ModConfig.Boss settings = config.boss;
		Vec3 center = novaCenter;
		Vec3 ground = new Vec3(center.x, center.y + 0.15, center.z);
		Vec3 burstAt = center.add(0.0, 1.0, 0.0);
		ParticleOptions particle = Fx.particle(settings.shockParticle, ParticleTypes.SNOWFLAKE);
		Fx.particles(level, burstAt, ParticleTypes.EXPLOSION_EMITTER, 1, 0.0, 0.0);
		Fx.particles(level, burstAt, ParticleTypes.SONIC_BOOM, 1, 0.0, 0.0);
		Fx.particles(level, burstAt, ParticleTypes.GUST_EMITTER_LARGE, 1, 0.0, 0.0);
		Fx.particles(level, burstAt, ParticleTypes.WHITE_ASH, 70, 2.0, 0.14);
		Fx.particles(level, burstAt, particle, settings.shockParticleCount, 1.8, 0.16);
		Fx.ring(level, ground, settings.novaRadius, 46, particle, 0.08);
		Fx.ring(level, burstAt, Math.max(1.5, settings.novaRadius * 0.5), 30, ParticleTypes.END_ROD, 0.06);
		Fx.shake(level, burstAt, (float) Math.min(10.0, Math.max(5.0, settings.novaRadius * 0.7)),
				ParticleTypes.EXPLOSION);
		Fx.sound(level, burstAt, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE, 1.2f, 0.9f);
		Fx.sound(level, burstAt, SoundEvents.GLASS_BREAK, SoundSource.HOSTILE, 2.0f, 0.5f);
		Fx.sound(level, burstAt, SoundEvents.BREEZE_SHOOT, SoundSource.HOSTILE, 1.4f, 0.6f);
		double radiusSq = settings.novaRadius * settings.novaRadius;
		for (ServerPlayer player : level.players()) {
			if (!isAttackable(player)) {
				continue;
			}
			double dx = player.getX() - center.x;
			double dz = player.getZ() - center.z;
			if (dx * dx + dz * dz > radiusSq || Math.abs(player.getY() - center.y) > 6.0) {
				continue;
			}
			damageByMagic(player, settings.novaDamage, level);
			applySlow(player, settings.novaSlowTicks, 1);
			pushAwayFrom(player, center, 0.9);
		}
		novaWaveTicksLeft = NOVA_WAVE_TICKS;
		recoveryTicksLeft = Math.max(recoveryTicksLeft, 26);
	}

	private static void renderNovaWave(ServerLevel level, ModConfig config) {
		double progress = 1.0 - Math.max(0, novaWaveTicksLeft) / (double) NOVA_WAVE_TICKS;
		progress = Math.max(0.0, Math.min(1.0, progress));
		ParticleOptions particle = Fx.particle(config.boss.shockParticle, ParticleTypes.SNOWFLAKE);
		double radius = Math.max(0.6, config.boss.novaRadius * (0.15 + 0.85 * progress));
		Vec3 ground = new Vec3(novaCenter.x, novaCenter.y + 0.12, novaCenter.z);
		Fx.ring(level, ground, radius, 40, particle, 0.04);
		Fx.ring(level, ground, radius * 0.86, 30, ParticleTypes.END_ROD, 0.03);
		Fx.particles(level, ground.add(0.0, 0.4, 0.0), ParticleTypes.WHITE_ASH, 6, radius * 0.3, 0.03);
	}

	// --- «Ледяной рывок» ---

	private static boolean startDash(ModConfig config, ServerLevel level, ServerPlayer target) {
		if (boss == null) {
			return false;
		}
		ModConfig.Boss settings = config.boss;
		Vec3 from = boss.position();
		Vec3 to = target.position();
		double rawX = to.x - from.x;
		double rawZ = to.z - from.z;
		double rawLength = Math.hypot(rawX, rawZ);
		Vec3 dir;
		if (rawLength < 0.1) {
			Vec3 look = target.getLookAngle();
			dir = new Vec3(-look.x, 0.0, -look.z);
			if (dir.lengthSqr() < 1.0E-4) {
				dir = new Vec3(1.0, 0.0, 0.0);
			}
		} else {
			dir = new Vec3(rawX, 0.0, rawZ);
		}
		dashDir = dir.normalize();
		dashDistance = Math.min(settings.dashMaxDistance, Math.max(4.0, rawLength + 3.0));
		dashTelegraphTotal = Math.max(5, settings.dashTelegraphTicks);
		dashTelegraphLeft = dashTelegraphTotal;
		dashTicksLeft = 0;
		DASH_HIT.clear();
		boss.getNavigation().stop();
		boss.setDeltaMovement(Vec3.ZERO);
		boss.hurtMarked = true;
		float yaw = (float) (Math.toDegrees(Math.atan2(dashDir.z, dashDir.x)) - 90.0);
		boss.setYRot(yaw);
		boss.setYBodyRot(yaw);
		boss.setYHeadRot(yaw);
		Vec3 head = from.add(0.0, Math.max(1.0, boss.getBbHeight() * 0.7), 0.0);
		Fx.sound(level, head, SoundEvents.BREEZE_CHARGE, SoundSource.HOSTILE, 1.6f, 0.7f);
		Fx.sound(level, head, SoundEvents.SNOW_GOLEM_SHOOT, SoundSource.HOSTILE, 1.2f, 0.5f);
		Fx.sound(level, head, SoundEvents.RAVAGER_ROAR, SoundSource.HOSTILE, 1.0f, 0.7f);
		return true;
	}

	private static void renderDashTelegraph(ServerLevel level, ModConfig config) {
		if (boss == null) {
			return;
		}
		ModConfig.Boss settings = config.boss;
		double progress = 1.0 - Math.max(0, dashTelegraphLeft) / (double) Math.max(1, dashTelegraphTotal);
		progress = Math.max(0.0, Math.min(1.0, progress));
		ParticleOptions lane = Fx.particle(settings.attackWindupParticle, ParticleTypes.SNOWFLAKE);
		Vec3 from = boss.position();
		int steps = Math.max(6, (int) Math.round(dashDistance * 1.4));
		double halfWidth = 1.25;
		double px = -dashDir.z;
		double pz = dashDir.x;
		for (int i = 1; i <= steps; i++) {
			double d = dashDistance * i / steps;
			double x = from.x + dashDir.x * d;
			double z = from.z + dashDir.z * d;
			double y = findGroundY(level, x, from.y, z, 1, 6) + 0.12;
			level.sendParticles(lane, x + px * halfWidth, y, z + pz * halfWidth, 1, 0.02, 0.05, 0.02, 0.0);
			level.sendParticles(lane, x - px * halfWidth, y, z - pz * halfWidth, 1, 0.02, 0.05, 0.02, 0.0);
		}
		// «Бегущий» к цели импульс показывает, куда именно ударит рывок.
		double front = dashDistance * Math.min(1.0, progress * 1.05 + 0.05);
		for (int i = 0; i < 4; i++) {
			double d = Math.max(0.5, front - i * 0.7);
			double x = from.x + dashDir.x * d;
			double z = from.z + dashDir.z * d;
			double y = findGroundY(level, x, from.y, z, 1, 6) + 0.2;
			level.sendParticles(ParticleTypes.END_ROD, x, y, z, 2, 0.08, 0.08, 0.08, 0.02);
		}
	}

	private static void beginDash(ServerLevel level, ModConfig.Boss settings) {
		if (boss == null) {
			return;
		}
		dashTicksLeft = Math.max(1, (int) Math.ceil(dashDistance / Math.max(0.2, settings.dashSpeed)));
		boss.setNoGravity(true);
		boss.setDeltaMovement(Vec3.ZERO);
		boss.hurtMarked = true;
		Vec3 at = boss.position().add(0.0, Math.max(1.0, boss.getBbHeight() * 0.6), 0.0);
		Fx.sound(level, at, SoundEvents.BREEZE_SHOOT, SoundSource.HOSTILE, 1.7f, 0.7f);
		Fx.sound(level, at, SoundEvents.GLASS_BREAK, SoundSource.HOSTILE, 1.3f, 0.8f);
		Fx.particles(level, at, ParticleTypes.GUST, 1, 0.0, 0.0);
	}

	private static void tickDash(ServerLevel level, ModConfig.Boss settings, int ticks) {
		if (boss == null) {
			dashTicksLeft = 0;
			return;
		}
		double step = Math.max(0.2, settings.dashSpeed) * ticks;
		Vec3 from = boss.position();
		double nx = from.x + dashDir.x * step;
		double nz = from.z + dashDir.z * step;
		double ny = findGroundY(level, nx, from.y, nz, 0, 6);
		// Не взбираемся выше одного блока за шаг и не проваливаемся сквозь пол.
		ny = Math.min(ny, from.y + 1.0);
		Vec3 next = new Vec3(nx, ny, nz);
		boss.setPos(next.x, next.y, next.z);
		boss.setDeltaMovement(Vec3.ZERO);
		boss.hurtMarked = true;
		float yaw = (float) (Math.toDegrees(Math.atan2(dashDir.z, dashDir.x)) - 90.0);
		boss.setYRot(yaw);
		boss.setYBodyRot(yaw);

		double hitRadiusSq = 1.9 * 1.9;
		for (ServerPlayer player : level.players()) {
			if (!isAttackable(player) || DASH_HIT.contains(player.getUUID())) {
				continue;
			}
			double dx = player.getX() - next.x;
			double dz = player.getZ() - next.z;
			if (dx * dx + dz * dz > hitRadiusSq || Math.abs(player.getY() - next.y) > 3.0) {
				continue;
			}
			DASH_HIT.add(player.getUUID());
			damageByBoss(player, settings.dashDamage, level);
			applySlow(player, settings.dashSlowTicks, 1);
			pushAwayFrom(player, next, 0.85);
		}

		ParticleOptions trail = Fx.particle(settings.attackParticle, ParticleTypes.SNOWFLAKE);
		Vec3 now = next.add(0.0, Math.max(1.0, boss.getBbHeight() * 0.5), 0.0);
		Fx.particles(level, now, trail, 10, 0.7, 0.08);
		Fx.particles(level, now, ParticleTypes.WHITE_ASH, 8, 0.6, 0.04);
		Fx.particles(level, next.add(0.0, 0.2, 0.0), ParticleTypes.CLOUD, 4, 0.5, 0.02);
		Fx.line(level, from.add(0.0, 0.6, 0.0), next.add(0.0, 0.6, 0.0), 5, ParticleTypes.SNOWFLAKE, 0.02);

		dashTicksLeft -= ticks;
		if (dashTicksLeft <= 0) {
			dashTicksLeft = 0;
			boss.setNoGravity(false);
			boss.getNavigation().stop();
			Vec3 end = boss.position();
			Fx.ring(level, new Vec3(end.x, end.y + 0.15, end.z), 2.4, 24, trail, 0.06);
			Fx.particles(level, end.add(0.0, 0.6, 0.0), ParticleTypes.CLOUD, 12, 0.8, 0.03);
			Fx.particles(level, end.add(0.0, 0.8, 0.0), ParticleTypes.SNOWFLAKE, 24, 1.0, 0.1);
			Fx.sound(level, end, SoundEvents.GLASS_BREAK, SoundSource.HOSTILE, 1.0f, 0.9f);
			recoveryTicksLeft = Math.max(recoveryTicksLeft, 26);
		}
	}

	// --- «Снежный шаг» ---

	// --- «Сбивающий порыв» (анти-элитра / анти-булава) ---

	private static boolean isHoldingMace(ServerPlayer player) {
		return player.getMainHandItem().is(Items.MACE) || player.getOffhandItem().is(Items.MACE);
	}

	/** Проверяет, представляет ли игрок реальную воздушную угрозу (элитры или булава в полёте), а не обычный прыжок. */
	private static boolean isRealAirThreat(ServerPlayer player, Vec3 bossCenter) {
		if (player.isFallFlying()) {
			return true;
		}
		boolean holdingMace = isHoldingMace(player);
		boolean wearingElytra = player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA);
		if (!player.onGround() && (holdingMace || wearingElytra) && player.getY() > bossCenter.y + 3.0) {
			return true;
		}
		return holdingMace && player.fallDistance > 2.0f;
	}

	/** Ищет цель в воздухе: реальную угрозу на элитрах или с булавой в прыжке/падении, а не обычный прыжок. */
	private static ServerPlayer findAntiAirTarget(ServerLevel level, Vec3 center, double radius) {
		ServerPlayer best = null;
		int bestScore = 0;
		double bestDistSq = Double.MAX_VALUE;
		double radiusSq = radius * radius;
		for (ServerPlayer player : level.players()) {
			if (!player.isAlive() || player.isSpectator() || player.isCreative()) {
				continue;
			}
			double distSq = player.position().distanceToSqr(center);
			if (distSq > radiusSq) {
				continue;
			}
			if (!isRealAirThreat(player, center)) {
				continue;
			}
			int score = 0;
			if (player.isFallFlying()) {
				score += 100;
			}
			if (isHoldingMace(player)) {
				score += 60;
			}
			if (player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
				score += 25;
			}
			if (!player.onGround() && player.getY() > center.y + 3.0) {
				score += 45;
			}
			if (player.getY() > center.y + 4.5) {
				score += 20;
			}
			if (score <= 0) {
				continue;
			}
			if (score > bestScore || (score == bestScore && distSq < bestDistSq)) {
				best = player;
				bestScore = score;
				bestDistSq = distSq;
			}
		}
		return best;
	}

	private static boolean hasUrgentAirThreat(ServerLevel level, Vec3 center, double radius) {
		double r = Math.max(4.0, radius);
		double radiusSq = r * r;
		for (ServerPlayer player : level.players()) {
			if (!player.isAlive() || player.isSpectator() || player.isCreative()) {
				continue;
			}
			if (player.position().distanceToSqr(center) > radiusSq) {
				continue;
			}
			if (isRealAirThreat(player, center)) {
				return true;
			}
		}
		return false;
	}

	private static boolean startAntiAir(ModConfig config, ServerLevel level) {
		return startAntiAir(config, level, false);
	}

	private static boolean startAntiAir(ModConfig config, ServerLevel level, boolean reactive) {
		if (boss == null) {
			return false;
		}
		ModConfig.Boss settings = config.boss;
		double search = Math.max(settings.antiAirRadius, settings.aggroRadius);
		ServerPlayer target = findAntiAirTarget(level, boss.position(), search);
		if (target == null) {
			return false;
		}
		int telegraph = reactive
				? Math.max(0, settings.antiAirReactTelegraphTicks)
				: Math.max(5, settings.antiAirTelegraphTicks);
		antiAirReactCooldown = Math.max(10, settings.antiAirReactCooldownTicks);
		antiAirTargetId = target.getUUID();
		if (telegraph <= 0) {
			MinecraftServer server = level.getServer();
			if (server != null) {
				broadcast(server, settings.antiAirMessage.replace("{name}", target.getScoreboardName()));
				triggerAntiAir(server, config, level);
			}
			return true;
		}
		antiAirTicksLeft = telegraph;
		antiAirTotalTicks = 0;
		Vec3 head = boss.position().add(0.0, Math.max(1.0, boss.getBbHeight() * 0.85), 0.0);
		Fx.sound(level, head, SoundEvents.BREEZE_INHALE, SoundSource.HOSTILE, 1.6f, 0.7f);
		if (level.getServer() != null) {
			broadcast(level.getServer(), settings.antiAirMessage.replace("{name}", target.getScoreboardName()));
		}
		return true;
	}

	private static void renderAntiAirTelegraph(ServerLevel level, ModConfig config) {
		ModConfig.Boss settings = config.boss;
		Vec3 center = boss != null ? boss.position() : origin;
		double radius = Math.max(2.0, settings.antiAirRadius);
		int points = 20;
		double spin = phaseTick * 0.35;
		double grow = 0.35 + 0.65 * ((phaseTick % 10) / 10.0);
		for (int i = 0; i < points; i++) {
			double angle = Math.PI * 2.0 * i / points + spin;
			double r = radius * grow;
			double x = center.x + Math.cos(angle) * r;
			double z = center.z + Math.sin(angle) * r;
			level.sendParticles(ParticleTypes.SNOWFLAKE, x, center.y + 0.3, z, 1, 0.05, 0.25, 0.05, 0.02);
			if (i % 5 == 0) {
				level.sendParticles(ParticleTypes.CLOUD, x, center.y + 0.2, z, 1, 0.05, 0.1, 0.05, 0.01);
			}
		}
		ServerPlayer target = antiAirTargetId == null || level.getServer() == null ? null
				: level.getServer().getPlayerList().getPlayer(antiAirTargetId);
		if (target != null) {
			Fx.ring(level, target.position().add(0.0, 0.1, 0.0), 1.6, 10,
					ParticleTypes.SNOWFLAKE, 0.02);
		}
	}

	private static void triggerAntiAir(MinecraftServer server, ModConfig config, ServerLevel level) {
		ModConfig.Boss settings = config.boss;
		Vec3 center = boss != null ? boss.position() : origin;
		antiAirTotalTicks = Math.max(10, settings.antiAirDurationTicks);
		antiAirTicksLeft = 0;
		ServerPlayer marked = antiAirTargetId == null ? null
				: server.getPlayerList().getPlayer(antiAirTargetId);
		double radius = Math.max(4.0, settings.antiAirRadius);
		double radiusSq = radius * radius;
		Vec3 head = center.add(0.0, Math.max(1.0, boss != null ? boss.getBbHeight() * 0.8 : 1.5), 0.0);
		Fx.sound(level, head, SoundEvents.BREEZE_WHIRL, SoundSource.HOSTILE, 2.0f, 0.55f);
		Fx.sound(level, head, SoundEvents.BREEZE_INHALE, SoundSource.HOSTILE, 1.4f, 0.45f);
		Fx.particles(level, center.add(0.0, 0.5, 0.0), ParticleTypes.CLOUD, 40, 2.5, 0.12);
		Fx.ring(level, center.add(0.0, 0.3, 0.0), radius, 36, ParticleTypes.SNOWFLAKE, 0.05);
		for (ServerPlayer player : level.players()) {
			if (!player.isAlive() || player.isSpectator() || player.isCreative()) {
				continue;
			}
			boolean inZone = player.position().distanceToSqr(center) <= radiusSq;
			if (!inZone && player != marked) {
				continue;
			}
			boolean threat = isRealAirThreat(player, center) || MACE_PIN_TICKS.containsKey(player.getUUID());
			if (!threat) {
				continue;
			}
			knockDownAntiAir(player, settings);
		}
	}

	private static void knockDownAntiAir(ServerPlayer player, ModConfig.Boss settings) {
		if (player.isFallFlying()) {
			player.stopFallFlying();
		}
		Vec3 velocity = player.getDeltaMovement();
		double pull = Math.max(0.2, settings.antiAirKnockdown);
		player.setDeltaMovement(velocity.x * 0.25, Math.min(velocity.y, 0.0) - pull, velocity.z * 0.25);
		player.hurtMarked = true;
		player.resetFallDistance();
		if (settings.antiAirSlowTicks > 0) {
			player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, settings.antiAirSlowTicks, 1));
		}
		if (settings.antiAirDamage > 0.0f && player.level() instanceof ServerLevel level) {
			damageByMagic(player, settings.antiAirDamage, level);
		}
	}

	/** Анти-воздушная зона: пока она активна, элитры сбиваются, а игроков в воздухе тянет вниз. */
	private static void tickAntiAirZone(ServerLevel level, ModConfig config) {
		if (boss == null) {
			antiAirTotalTicks = 0;
			return;
		}
		ModConfig.Boss settings = config.boss;
		Vec3 center = boss.position();
		double radius = Math.max(4.0, settings.antiAirRadius);
		double radiusSq = radius * radius;
		if (phaseTick % 3L == 0L) {
			double spin = phaseTick * 0.25;
			double grow = 0.45 + 0.55 * ((phaseTick % 12) / 12.0);
			for (int i = 0; i < 16; i++) {
				double angle = Math.PI * 2.0 * i / 16 + spin;
				double r = radius * grow;
				double x = center.x + Math.cos(angle) * r;
				double z = center.z + Math.sin(angle) * r;
				level.sendParticles(ParticleTypes.SNOWFLAKE, x, center.y + 0.4, z,
						1, 0.02, 0.35, 0.02, 0.02);
			}
		}
		double pull = Math.max(0.15, settings.antiAirKnockdown * 0.35);
		for (ServerPlayer player : level.players()) {
			if (!player.isAlive() || player.isSpectator() || player.isCreative()) {
				continue;
			}
			if (player.position().distanceToSqr(center) > radiusSq) {
				continue;
			}
			boolean wasFallFlying = player.isFallFlying();
			if (wasFallFlying) {
				player.stopFallFlying();
			}
			boolean pinned = MACE_PIN_TICKS.containsKey(player.getUUID());
			if (!pinned && !wasFallFlying && !isRealAirThreat(player, center)) {
				continue;
			}
			if (player.onGround()) {
				continue;
			}
			Vec3 velocity = player.getDeltaMovement();
			double targetY = isHoldingMace(player) && velocity.y > 0.05
					? -pull
					: Math.max(-2.5, Math.min(velocity.y, 0.0) - pull);
			player.setDeltaMovement(velocity.x * 0.55, targetY, velocity.z * 0.55);
			player.hurtMarked = true;
			player.resetFallDistance();
		}
	}

	/** Проверяет, нанесён ли удар булавой. */
	private static boolean isMaceAttack(DamageSource source) {
		if (source == null) {
			return false;
		}
		ItemStack weapon = source.getWeaponItem();
		if (weapon != null && weapon.is(Items.MACE)) {
			return true;
		}
		return source.getDirectEntity() instanceof LivingEntity attacker
				&& attacker.getMainHandItem().is(Items.MACE);
	}

	/**
	 * Уменьшает входящий урон по боссу от булавы согласно {@code boss.maceDamageReductionPercent},
	 * а затем ограничивает потолком {@code boss.maceMaxDamage} (если &gt; 0).
	 * Вызывается из {@code LivingEntityMaceResistanceMixin} на входе в {@code hurtServer}.
	 */
	public static float adjustBossDamage(LivingEntity entity, DamageSource source, float amount) {
		if (phase != Phase.BOSS || amount <= 0.0f || !isBoss(entity) || !isMaceAttack(source)) {
			return amount;
		}
		ModConfig.Boss settings = ModConfig.get().boss;
		float result = amount;
		double percent = Math.max(0.0, Math.min(95.0, settings.maceDamageReductionPercent));
		if (percent > 0.0) {
			result = (float) (result * (1.0 - percent / 100.0));
		}
		double cap = settings.maceMaxDamage;
		if (cap > 0.0 && result > cap) {
			result = (float) cap;
		}
		return result;
	}

	/**
	 * Учитывает попадания булавой в окне комбо: позволяет нанести до
	 * {@code antiAirMaceMaxComboHits} ударов (давая шанс на пару удачных попаданий),
	 * после чего включает 1-тиковое сбивание подброса от «Порыва ветра» и уходит на перезарядку.
	 */
	private static void queueMaceCounter(ServerPlayer player, ModConfig.Boss settings) {
		if (!settings.antiAirEnabled || !settings.antiAirReactOnMaceHit || player == null) {
			return;
		}
		if (maceCounterCooldown > 0) {
			return;
		}
		if (player.fallDistance <= 1.4f && !player.isFallFlying()) {
			return;
		}
		UUID id = player.getUUID();
		long now = phaseTick;
		Long resetAt = MACE_COMBO_RESET_TICK.get(id);
		int count = (resetAt == null || now > resetAt) ? 0 : MACE_COMBO_COUNT.getOrDefault(id, 0);
		count++;
		int window = Math.max(20, settings.antiAirMaceComboWindowTicks);
		MACE_COMBO_RESET_TICK.put(id, now + window);
		int maxCombo = Math.max(1, settings.antiAirMaceMaxComboHits);
		if (count < maxCombo) {
			MACE_COMBO_COUNT.put(id, count);
			return;
		}
		MACE_COMBO_COUNT.remove(id);
		MACE_COMBO_RESET_TICK.remove(id);
		maceCounterCooldown = Math.max(0, settings.antiAirMaceHitCooldownTicks);
		PENDING_MACE_SLAM.put(id, 1);
		if (settings.antiAirMacePinTicks > 0) {
			MACE_PIN_TICKS.merge(id, settings.antiAirMacePinTicks, Math::max);
		}
	}

	/**
	 * Выполняется каждый серверный тик (независимо от {@code general.tickIntervalTicks}),
	 * чтобы гарантированно гасить подброс от зачарования «Порыв ветра» и повторные отскоки.
	 */
	private static void tickMaceCounters(MinecraftServer server, ModConfig config) {
		if (antiAirReactCooldown > 0) {
			antiAirReactCooldown--;
		}
		if (maceCounterCooldown > 0) {
			maceCounterCooldown--;
		}
		if (maceSlamFxCooldown > 0) {
			maceSlamFxCooldown--;
		}
		ModConfig.Boss settings = config.boss;
		if (!PENDING_MACE_SLAM.isEmpty()) {
			Iterator<Map.Entry<UUID, Integer>> it = PENDING_MACE_SLAM.entrySet().iterator();
			while (it.hasNext()) {
				Map.Entry<UUID, Integer> entry = it.next();
				int wait = entry.getValue() - 1;
				if (wait > 0) {
					entry.setValue(wait);
					continue;
				}
				it.remove();
				ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
				if (player != null && player.isAlive() && !player.isSpectator() && !player.isCreative()) {
					slamPlayerFromMace(player, settings);
				}
			}
		}
		if (!MACE_PIN_TICKS.isEmpty()) {
			double pinDown = Math.min(1.8, Math.max(0.45, settings.antiAirKnockdown * 0.45));
			Iterator<Map.Entry<UUID, Integer>> it = MACE_PIN_TICKS.entrySet().iterator();
			while (it.hasNext()) {
				Map.Entry<UUID, Integer> entry = it.next();
				int left = entry.getValue() - 1;
				if (left <= 0) {
					it.remove();
					continue;
				}
				entry.setValue(left);
				ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
				if (player == null || !player.isAlive() || player.isSpectator() || player.isCreative()) {
					it.remove();
					continue;
				}
				if (player.isFallFlying()) {
					player.stopFallFlying();
				}
				double currentY = player.getY();
				Double prevY = LAST_PLAYER_Y.get(player.getUUID());
				double dy = prevY == null ? 0.0 : currentY - prevY;
				Vec3 velocity = player.getDeltaMovement();
				boolean launchedOrHigh = player.isFallFlying()
						|| (!player.onGround() && (velocity.y > 0.05 || dy > 0.08
								|| (boss != null && currentY > boss.getY() + 2.2)));
				if (launchedOrHigh) {
					player.setDeltaMovement(velocity.x * 0.4, -pinDown, velocity.z * 0.4);
					player.hurtMarked = true;
					player.resetFallDistance();
				}
			}
		}
		// Обновляем предыдущую Y-координату каждый тик, чтобы на следующем тике точно ловить dy от Wind Burst.
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (player.isAlive() && !player.isSpectator() && !player.isCreative()) {
				LAST_PLAYER_Y.put(player.getUUID(), player.getY());
			} else {
				LAST_PLAYER_Y.remove(player.getUUID());
			}
		}
	}

	/** Мгновенный срыв подброса и элитр у игрока после удара булавой по боссу. */
	private static void slamPlayerFromMace(ServerPlayer player, ModConfig.Boss settings) {
		if (player.isFallFlying()) {
			player.stopFallFlying();
		}
		Vec3 velocity = player.getDeltaMovement();
		double pull = Math.max(0.6, settings.antiAirKnockdown * 0.75);
		player.setDeltaMovement(velocity.x * 0.25, -Math.max(pull, Math.max(0.0, velocity.y) * 0.5), velocity.z * 0.25);
		player.hurtMarked = true;
		player.resetFallDistance();
		if (settings.antiAirSlowTicks > 0) {
			player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, Math.min(settings.antiAirSlowTicks, 40), 1));
		}
		if (maceSlamFxCooldown <= 0 && player.level() instanceof ServerLevel level) {
			maceSlamFxCooldown = 10;
			Vec3 at = player.position();
			Fx.sound(level, at, SoundEvents.BREEZE_WHIRL, SoundSource.HOSTILE, 1.2f, 0.65f);
			Fx.particles(level, at.add(0.0, 0.8, 0.0), ParticleTypes.SNOWFLAKE, 14, 0.6, 0.08);
			Fx.ring(level, at.add(0.0, 0.15, 0.0), 1.8, 12, ParticleTypes.CLOUD, 0.02);
		}
	}

	private static boolean tryStartBlink(ModConfig config, ServerLevel level) {
		if (boss == null || !bossAlive()) {
			return false;
		}
		ModConfig.Boss settings = config.boss;
		double triggerSq = settings.blinkTriggerDistance * settings.blinkTriggerDistance;
		ServerPlayer close = null;
		double best = triggerSq;
		for (ServerPlayer player : level.players()) {
			if (!isAttackable(player)) {
				continue;
			}
			double distance = player.distanceToSqr(boss.position());
			if (distance <= best) {
				best = distance;
				close = player;
			}
		}
		if (close == null) {
			return false;
		}
		Vec3 target = chooseBlinkTarget(level, settings, close);
		if (target == null) {
			// Не нашли свободного места — не долбим проверку каждый тик.
			blinkCooldown = 15;
			return false;
		}
		blinkTarget = target;
		blinkTicksLeft = BLINK_TELEGRAPH_TICKS;
		blinkCooldown = Math.max(10, settings.blinkCooldownTicks);
		boss.getNavigation().stop();
		boss.setDeltaMovement(Vec3.ZERO);
		boss.hurtMarked = true;
		Fx.sound(level, boss.position().add(0.0, 1.0, 0.0), SoundEvents.BREEZE_INHALE,
				SoundSource.HOSTILE, 1.5f, 1.1f);
		return true;
	}

	private static Vec3 chooseBlinkTarget(ServerLevel level, ModConfig.Boss settings, ServerPlayer player) {
		if (boss == null) {
			return null;
		}
		Vec3 from = player.position();
		Vec3 away = boss.position().subtract(from);
		double len = Math.hypot(away.x, away.z);
		double baseAngle;
		if (len < 0.2) {
			Vec3 look = player.getLookAngle();
			baseAngle = Math.atan2(-look.z, -look.x);
		} else {
			baseAngle = Math.atan2(away.z, away.x);
		}
		double distance = Math.max(settings.blinkTriggerDistance + 2.0, settings.blinkDistance);
		for (int attempt = 0; attempt < 5; attempt++) {
			double angle = baseAngle + (attempt == 0 ? 0.0 : (level.random.nextDouble() - 0.5) * 2.4);
			double x = from.x + Math.cos(angle) * distance;
			double z = from.z + Math.sin(angle) * distance;
			double y = findGroundY(level, x, from.y, z, 1, 16);
			if (Math.abs(y - from.y) > 20.0) {
				continue;
			}
			if (isFreeSpot(level, x, y, z)) {
				return new Vec3(x, y, z);
			}
		}
		return null;
	}

	private static boolean isFreeSpot(ServerLevel level, double x, double y, double z) {
		if (boss == null) {
			return false;
		}
		double half = Math.max(0.4, boss.getBbWidth() * 0.5);
		double height = Math.max(1.8, boss.getBbHeight() * 0.9);
		AABB box = new AABB(x - half, y + 0.05, z - half, x + half, y + height, z + half);
		return level.noCollision(boss, box);
	}

	private static void renderBlinkTelegraph(ServerLevel level) {
		if (boss == null) {
			return;
		}
		double progress = 1.0 - Math.max(0, blinkTicksLeft) / (double) BLINK_TELEGRAPH_TICKS;
		progress = Math.max(0.0, Math.min(1.0, progress));
		Vec3 center = boss.position().add(0.0, Math.max(1.0, boss.getBbHeight() * 0.5), 0.0);
		double radius = 3.4 * (1.0 - progress) + 0.4;
		Fx.ring(level, center, radius, 18, ParticleTypes.SNOWFLAKE, 0.0);
		Fx.particles(level, center, ParticleTypes.WHITE_ASH, 8, Math.max(0.2, 0.6 * radius), 0.01);
		Fx.particles(level, center, ParticleTypes.SNOWFLAKE, 6, 0.4, 0.0);
	}

	private static void finishBlink(ServerLevel level) {
		if (boss == null || blinkTarget == null) {
			blinkTicksLeft = 0;
			blinkTarget = null;
			return;
		}
		ModConfig.Boss settings = ModConfig.get().boss;
		Vec3 from = boss.position();
		Vec3 to = blinkTarget;
		blinkTarget = null;

		// Растворение в метели на старом месте.
		Fx.particles(level, from.add(0.0, Math.max(0.8, boss.getBbHeight() * 0.5), 0.0),
				Fx.particle(settings.vanishParticle, ParticleTypes.CLOUD), 26, 0.9, 0.06);
		Fx.particles(level, from.add(0.0, 0.2, 0.0), ParticleTypes.SNOWFLAKE, 26, 1.0, 0.1);
		Fx.particles(level, from.add(0.0, 0.5, 0.0), ParticleTypes.WHITE_ASH, 20, 0.8, 0.06);
		Fx.ring(level, from.add(0.0, 0.2, 0.0), 1.8, 20, ParticleTypes.SNOWFLAKE, 0.05);
		Fx.sound(level, from, SoundEvents.ENDERMAN_TELEPORT, SoundSource.HOSTILE, 1.2f, 0.6f);

		boss.snapTo(to.x, to.y, to.z, boss.getYRot(), 0.0f);
		boss.setDeltaMovement(Vec3.ZERO);
		boss.setNoGravity(false);
		boss.hurtMarked = true;

		// Появление в новом месте.
		Vec3 land = boss.position();
		Vec3 center = land.add(0.0, Math.max(0.8, boss.getBbHeight() * 0.5), 0.0);
		Fx.particles(level, center, ParticleTypes.SMALL_GUST, 1, 0.0, 0.0);
		Fx.particles(level, center, ParticleTypes.SNOWFLAKE, 36, 1.2, 0.12);
		Fx.particles(level, land.add(0.0, 0.2, 0.0), ParticleTypes.CLOUD, 16, 1.2, 0.04);
		Fx.particles(level, land.add(0.0, 0.5, 0.0), ParticleTypes.WHITE_ASH, 24, 1.0, 0.06);
		Fx.ring(level, land.add(0.0, 0.2, 0.0), 2.4, 24, ParticleTypes.SNOWFLAKE, 0.08);
		Fx.sound(level, land, SoundEvents.ENDERMAN_TELEPORT, SoundSource.HOSTILE, 1.5f, 0.9f);
		Fx.sound(level, land, SoundEvents.SNOW_GOLEM_HURT, SoundSource.HOSTILE, 1.0f, 0.8f);

		ServerPlayer target = nearestTarget(level, land, settings.aggroRadius);
		if (target != null) {
			double dx = target.getX() - land.x;
			double dz = target.getZ() - land.z;
			float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
			boss.setYRot(yaw);
			boss.setYBodyRot(yaw);
			boss.setYHeadRot(yaw);
			boss.getLookControl().setLookAt(target, 60.0f, 60.0f);
		}
		attackCooldown = Math.max(attackCooldown, 24);
		recoveryTicksLeft = Math.max(recoveryTicksLeft, 10);
	}

	// --- Общие боевые хелперы ---

	private static void applySlow(ServerPlayer player, int ticks, int amplifier) {
		if (player == null || ticks <= 0 || !player.isAlive() || player.isSpectator() || player.isCreative()) {
			return;
		}
		player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, ticks, Math.max(0, amplifier),
				false, true, true));
	}

	/** Магический урон приёмов: броня его не режет, но защита и зачарования работают. */
	private static void damageByMagic(ServerPlayer player, float damage, ServerLevel level) {
		if (damage <= 0.0f || player == null || !isAttackable(player) || !player.isAlive()) {
			return;
		}
		DamageSource source = boss != null
				? level.damageSources().indirectMagic(boss, boss)
				: level.damageSources().magic();
		player.hurtServer(level, source, damage);
	}

	private static void damageByBoss(ServerPlayer player, float damage, ServerLevel level) {
		if (damage <= 0.0f || player == null || boss == null || !isAttackable(player) || !player.isAlive()) {
			return;
		}
		player.hurtServer(level, level.damageSources().mobAttack(boss), damage);
	}

	/** Отбрасывает игрока по горизонтали в сторону от source. */
	private static void pushAwayFrom(ServerPlayer player, Vec3 source, double strength) {
		if (player == null || source == null || strength <= 0.0) {
			return;
		}
		Vec3 direction = source.subtract(player.position());
		direction = new Vec3(direction.x, 0.0, direction.z);
		if (direction.lengthSqr() < 1.0E-4) {
			double angle = player.getRandom().nextDouble() * Math.PI * 2.0;
			direction = new Vec3(Math.cos(angle), 0.0, Math.sin(angle));
		}
		player.knockback(strength, direction.x, direction.z);
		player.hurtMarked = true;
	}

	/**
	 * Высота поверхности в колонке рядом с startY: ищет сверху вниз в окне
	 * [startY + up .. startY - down]. Если опоры нет — возвращает startY.
	 */
	private static double findGroundY(ServerLevel level, double x, double startY, double z, int up, int down) {
		int cx = (int) Math.floor(x);
		int cz = (int) Math.floor(z);
		int base = (int) Math.floor(startY);
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int cy = base + up; cy >= base - down; cy--) {
			if (cy <= level.getMinY() || cy >= level.getMaxY()) {
				continue;
			}
			pos.set(cx, cy, cz);
			BlockState state = level.getBlockState(pos);
			if (state.isAir()) {
				continue;
			}
			if (state.blocksMotion() || !state.getCollisionShape(level, pos).isEmpty()) {
				return cy + 1.0;
			}
		}
		return startY;
	}

	/** Полоса босса показывает его здоровье, а не только заряд интро. */
	private static void updateBossBar() {
		if (bar == null || boss == null) {
			return;
		}
		float max = boss.getMaxHealth();
		bar.setProgress(max <= 0.0f ? 0.0f : Math.max(0.0f, Math.min(1.0f, boss.getHealth() / max)));
	}

	private static BossEvent.BossBarColor parseBarColor(String raw, BossEvent.BossBarColor fallback) {
		if (raw == null || raw.isBlank()) {
			return fallback;
		}
		try {
			return BossEvent.BossBarColor.valueOf(raw.trim().toUpperCase(java.util.Locale.ROOT));
		} catch (IllegalArgumentException exception) {
			return fallback;
		}
	}

	/** Оформление полосы босса под текущую фазу: название и цвет. */
	private static void applyPhaseBar(ModConfig.Boss settings) {
		if (bar == null || settings == null) {
			return;
		}
		String title = settings.barTitle;
		BossEvent.BossBarColor color = parseBarColor(settings.barColor, BossEvent.BossBarColor.BLUE);
		if (currentPhase == 2) {
			if (hasText(settings.barTitlePhase2)) {
				title = settings.barTitlePhase2;
			}
			color = parseBarColor(settings.phase2BarColor, BossEvent.BossBarColor.PURPLE);
		} else if (currentPhase >= 3) {
			if (hasText(settings.barTitlePhase3)) {
				title = settings.barTitlePhase3;
			}
			color = parseBarColor(settings.phase3BarColor, BossEvent.BossBarColor.RED);
		}
		if (hasText(title)) {
			bar.setName(Texts.parse(title));
		}
		bar.setColor(color);
	}

	/**
	 * Снежок босса: обычный ванильный снаряд с нашим уроном. Новый тип сущности
	 * не регистрируем — клиент видит снежок, а логика живёт на сервере.
	 */
	private static final class BossSnowball extends Snowball {
		private final float damage;
		private final UUID targetId;
		private final boolean homing;
		private boolean applied;

		private BossSnowball(ServerLevel level, SnowGolem owner, float damage, UUID targetId, boolean homing) {
			super(EntityType.SNOWBALL, level);
			this.damage = damage;
			this.targetId = targetId;
			this.homing = homing;
			this.setOwner(owner);
			this.setItem(new ItemStack(Items.SNOWBALL));
		}

		@Override
		public void tick() {
			if (!applied && level() instanceof ServerLevel level) {
				steer(level);
			}
			super.tick();
		}

		/**
		 * Лёгкое подруливание к цели: снежок доворачивает к движущемуся игроку.
		 * Чем выше snowballInaccuracy, тем слабее наведение — поэтому разброс
		 * реально влияет на меткость, а не только на стартовый угол.
		 */
		private void steer(ServerLevel level) {
			if (!homing) {
				return;
			}
			ModConfig.Boss settings = ModConfig.get().boss;
			double inaccuracy = Math.max(0.0, Math.min(10.0, settings.snowballInaccuracy));
			double homing = settings.snowballHoming * (1.0 - inaccuracy / 10.0);
			if (homing <= 0.0 || targetId == null) {
				return;
			}
			ServerPlayer target = level.getServer().getPlayerList().getPlayer(targetId);
			if (target == null || !EventController.isAttackable(target) || target.level() != level) {
				return;
			}
			Vec3 pos = position();
			Vec3 velocity = getDeltaMovement();
			double speed = velocity.length();
			if (speed < 0.01) {
				return;
			}
			Vec3 aim = target.position().add(0.0, target.getBbHeight() * 0.6, 0.0);
			double travel = pos.distanceTo(aim) / speed;
			aim = aim.add(target.getDeltaMovement().scale(travel * 0.8));
			Vec3 delta = aim.subtract(pos);
			double drop = 0.5 * 0.03 * travel * travel;
			Vec3 desired = new Vec3(delta.x, delta.y + drop, delta.z);
			if (desired.lengthSqr() < 1.0E-6) {
				return;
			}
			Vec3 dir = velocity.normalize();
			Vec3 want = desired.normalize();
			// Если цель уже позади — не закручиваем снежок вокруг игрока,
			// а даём ему пролететь мимо (увернуться всё ещё можно).
			if (dir.dot(want) < 0.2) {
				return;
			}
			Vec3 steered = dir.scale(1.0 - homing).add(want.scale(homing));
			if (steered.lengthSqr() < 1.0E-6) {
				return;
			}
			setDeltaMovement(steered.normalize().scale(speed));
		}

		@Override
		protected void onHitEntity(EntityHitResult result) {
			if (applied || !(result.getEntity() instanceof ServerPlayer player)
					|| !EventController.isAttackable(player)
					|| !(player.level() instanceof ServerLevel level)) {
				return;
			}
			applied = true;
			applySnowballHit(player, damage, level, this);
		}
	}

	/**
	 * Урон снежка проходит как обычный снаряд: броня, зачарования и эффекты
	 * уменьшают его. Поэтому в полной броне босс бьёт заметно слабее.
	 * Ванильный отбрасывающий импульс ослабляется множителем snowballKnockback:
	 * снежок не должен откидывать игрока на несколько блоков от босса.
	 */
	private static boolean hitPlayer(ServerPlayer player, float damage, ServerLevel level,
									 Entity projectile) {
		if (damage <= 0.0f || !player.isAlive() || player.isSpectator() || player.isCreative()) {
			return false;
		}
		DamageSource source = level.damageSources().thrown(projectile, boss);
		double scale = Math.max(0.0, Math.min(1.0, ModConfig.get().boss.snowballKnockback));
		Vec3 before = player.getDeltaMovement();
		boolean hurt = player.hurtServer(level, source, damage);
		if (hurt && scale < 0.999) {
			Vec3 after = player.getDeltaMovement();
			player.setDeltaMovement(
					before.x + (after.x - before.x) * scale,
					before.y + (after.y - before.y) * scale,
					before.z + (after.z - before.z) * scale);
			player.hurtMarked = true;
		}
		return hurt;
	}

	private static void startShock(MinecraftServer server) {
		ModConfig config = ModConfig.get();
		// Прерываем все незавершённые приёмы, зоны и переходы фазы.
		cancelAbilities();
		if (!weaponLockManual && isWeaponLockActive()) {
			clearWeaponLock(server, true);
		}
		phase = Phase.SHOCK;
		phaseTick = 0L;
		titleShown = false;
		attackCharging = false;
		spawnIntroTicksLeft = 0;
		spawnLandingPending = false;
		repositionCooldown = 0;
		if (boss != null) {
			boss.getNavigation().stop();
			boss.setDeltaMovement(Vec3.ZERO);
			boss.hurtMarked = true;
		}
		Vec3 center = boss != null ? boss.position() : origin;
		ServerLevel level = boss != null && boss.level() instanceof ServerLevel sl
				? sl : (eventLevel != null ? eventLevel : server.overworld());

		double radiusSq = config.boss.shockRadius * config.boss.shockRadius;
		for (UUID id : PARTICIPANTS) {
			if (DEAD.contains(id)) {
				continue;
			}
			ServerPlayer player = server.getPlayerList().getPlayer(id);
			if (player == null || !player.isAlive() || player.isSpectator()) {
				continue;
			}
			if (player.level() == level && player.distanceToSqr(center) <= radiusSq) {
				Vec3 toBoss = center.subtract(player.position());
				player.knockback(config.boss.shockKnockback, toBoss.x, toBoss.z);
				player.hurtMarked = true;
			}
			player.addTag(SHOCK_TAG);
			SHOCKED.add(id);
		}

		ParticleOptions particle = Fx.particle(config.boss.shockParticle, ParticleTypes.SNOWFLAKE);
		Vec3 burst = center.add(0.0, 1.0, 0.0);
		Fx.particles(level, burst, ParticleTypes.EXPLOSION_EMITTER, 1, 0.0, 0.0);
		Fx.particles(level, burst, ParticleTypes.SONIC_BOOM, 1, 0.0, 0.0);
		Fx.particles(level, burst, particle, config.boss.shockParticleCount, 1.4, 0.14);
		Fx.particles(level, burst, ParticleTypes.WHITE_ASH, 60, 1.8, 0.1);
		Fx.particles(level, burst, ParticleTypes.CLOUD, 30, 1.6, 0.03);
		Fx.ring(level, new Vec3(center.x, center.y + 0.3, center.z), 2.0, 32, particle, 0.03);
		Fx.ring(level, new Vec3(center.x, origin.y + 0.2, center.z),
				Math.max(3.0, config.boss.shockRadius * 0.35), 32, particle, 0.02);
		Fx.sound(level, center, Fx.sound(config.boss.shockSound, SoundEvents.GENERIC_EXPLODE.value()),
				SoundSource.HOSTILE, config.boss.shockSoundVolume, config.boss.shockSoundPitch);
		Fx.sound(level, center, SoundEvents.GLASS_BREAK, SoundSource.HOSTILE, 2.0f, 0.5f);
		Fx.sound(level, center, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE, 0.8f, 0.6f);
		Fx.shake(level, center, (float) Math.max(4.0, config.boss.shockRadius * 0.35),
				ParticleTypes.EXPLOSION);
		if (bar != null) {
			bar.setColor(BossEvent.BossBarColor.WHITE);
			bar.setProgress(1.0f);
		}
	}

	private static void tickShock(MinecraftServer server, ModConfig config, long delta) {
		phaseTick += delta;
		Vec3 center = boss != null ? boss.position() : origin;
		ServerLevel level = boss != null && boss.level() instanceof ServerLevel sl
				? sl : (eventLevel != null ? eventLevel : server.overworld());
		double progress = Math.min(1.0, phaseTick / (double) Math.max(1L, config.boss.shockVanishDelayTicks));
		if (bar != null) {
			bar.setProgress((float) Math.max(0.0, 1.0 - progress));
		}
		if (phaseTick % 2L == 0L) {
			ParticleOptions particle = Fx.particle(config.boss.shockParticle, ParticleTypes.SNOWFLAKE);
			double radius = 2.0 + (config.boss.shockRadius - 2.0) * progress;
			Fx.ring(level, new Vec3(center.x, center.y + 0.3, center.z), radius, 28, particle, 0.02);
			Fx.ring(level, new Vec3(center.x, origin.y + 0.2, center.z), radius, 24, particle, 0.01);
			Fx.particles(level, new Vec3(center.x, center.y + 1.0, center.z),
					ParticleTypes.WHITE_ASH, 4, 1.2, 0.03);
		}
		long vanishLeft = config.boss.shockVanishDelayTicks - phaseTick;
		if (vanishLeft > 0L && vanishLeft <= 20L && phaseTick % 2L == 0L) {
			// Перед исчезновением частицы сжимаются к центру — эффект «всасывания».
			ParticleOptions particle = Fx.particle(config.boss.shockParticle, ParticleTypes.SNOWFLAKE);
			double radius = Math.max(0.4, 4.0 * vanishLeft / 20.0);
			Fx.ring(level, center.add(0.0, 1.0, 0.0), radius, 18, particle, 0.0);
			if (vanishLeft == 20L) {
				Fx.sound(level, center, SoundEvents.BREEZE_INHALE,
						SoundSource.HOSTILE, 1.6f, 0.6f);
			}
		}
		if (phaseTick >= config.boss.shockFreezeDelayTicks) {
			for (UUID id : SHOCKED) {
				ServerPlayer player = server.getPlayerList().getPlayer(id);
				if (player != null && player.isAlive() && !player.isSpectator()
						&& !player.getTags().contains(FROZEN_TAG)) {
					freezePlayer(player, player.position());
					actionBar(player, config.boss.shockFreezeMessage);
				}
			}
		}
		if (!titleShown && phaseTick >= config.boss.shockTitleDelayTicks) {
			titleShown = true;
			showTitle(server, config.boss.title, config.boss.subtitle,
					config.boss.titleFadeIn, config.boss.titleStay, config.boss.titleFadeOut);
		}
		if (phaseTick >= config.boss.shockVanishDelayTicks) {
			vanishBoss(server, config);
			releaseShock(server);
			hideBar();
			startBorder(server);
			phase = Phase.FROST;
			phaseTick = 0L;
			lastPlayerAnnounced = false;
			broadcast(server, config.boss.shockVanishMessage);
			broadcast(server, config.frost.frostStartMessage);
		}
	}

	private static void vanishBoss(MinecraftServer server, ModConfig config) {
		if (boss == null) {
			return;
		}
		Vec3 at = boss.position().add(0.0, 1.0, 0.0);
		ServerLevel level = boss.level() instanceof ServerLevel sl
				? sl : (eventLevel != null ? eventLevel : server.overworld());
		ParticleOptions particle = Fx.particle(config.boss.vanishParticle, ParticleTypes.CLOUD);
		Fx.particles(level, at, ParticleTypes.EXPLOSION_EMITTER, 1, 0.0, 0.0);
		Fx.particles(level, at, ParticleTypes.SONIC_BOOM, 1, 0.0, 0.0);
		Fx.ring(level, at, 2.2, 28, particle, 0.04);
		Fx.particles(level, at, particle, config.boss.vanishParticleCount, 1.6, 0.1);
		Fx.particles(level, at, ParticleTypes.SNOWFLAKE,
				Math.max(20, config.boss.vanishParticleCount / 2), 1.4, 0.08);
		Fx.particles(level, at, ParticleTypes.WHITE_ASH, 50, 1.2, 0.06);
		Fx.shake(level, at, 5.0f, ParticleTypes.EXPLOSION);
		Fx.sound(level, at, Fx.sound(config.boss.vanishSound, SoundEvents.SNOW_GOLEM_DEATH),
				SoundSource.HOSTILE, config.boss.vanishSoundVolume, config.boss.vanishSoundPitch);
		Fx.sound(level, at, SoundEvents.GLASS_BREAK, SoundSource.HOSTILE, 1.6f, 0.55f);
		Fx.sound(level, at, SoundEvents.BREEZE_WHIRL, SoundSource.HOSTILE, 1.2f, 0.6f);
		boss.discard();
		boss = null;
	}

	private static void releaseShock(MinecraftServer server) {
		for (UUID id : SHOCKED) {
			ServerPlayer player = server.getPlayerList().getPlayer(id);
			if (player == null) {
				continue;
			}
			player.removeTag(SHOCK_TAG);
			if (!DOOMED.containsKey(id)) {
				player.removeTag(FROZEN_TAG);
				FREEZE_ANCHOR.remove(id);
				FreezeVisuals.removeIceDisplay(id);
				FreezeVisuals.clearPowderFreeze(player);
				Vec3 at = player.position().add(0.0, 1.0, 0.0);
				ServerLevel level = player.level() instanceof ServerLevel sl
						? sl : (eventLevel != null ? eventLevel : server.overworld());
				Fx.particles(level, at, ParticleTypes.SNOWFLAKE, 24, 0.9, 0.05);
				Fx.particles(level, at, ParticleTypes.WHITE_ASH, 12, 0.6, 0.03);
				Fx.ring(level, player.position().add(0.0, 0.2, 0.0), 1.0, 14,
						ParticleTypes.SNOWFLAKE, 0.02);
				Fx.sound(level, at, SoundEvents.GLASS_BREAK,
						SoundSource.PLAYERS, 1.0f, 1.5f);
			}
			player.setCamera(player);
		}
		SHOCKED.clear();
	}

	// ------------------------------------------------------------------
	// Фаза мерзлоты
	// ------------------------------------------------------------------

	private static void tickFrost(MinecraftServer server, ModConfig config, long delta) {
		phaseTick += delta;
		ModConfig.Frost settings = config.frost;
		double rate = (settings.max - settings.start) / Math.max(1.0, settings.durationTicks);
		boolean lastPlayer = !PARTICIPANTS.isEmpty() && livingCount() <= 1;
		double multiplier = lastPlayer ? settings.lastPlayerMultiplier : 1.0;

		if (lastPlayer && !lastPlayerAnnounced) {
			lastPlayerAnnounced = true;
			broadcast(server, settings.lastPlayerMessage
					.replace("{multiplier}", formatNumber(settings.lastPlayerMultiplier)));
		} else if (!lastPlayer) {
			lastPlayerAnnounced = false;
		}

		for (UUID id : new HashSet<>(PARTICIPANTS)) {
			if (DEAD.contains(id) || DOOMED.containsKey(id)) {
				continue;
			}
			double value = FROST.getOrDefault(id, settings.start) + rate * multiplier * delta;
			if (value >= settings.max) {
				FROST.put(id, settings.max);
				doom(id, server, config);
			} else {
				FROST.put(id, Math.max(settings.min, value));
			}
		}

		for (Map.Entry<UUID, Long> entry : new HashMap<>(DOOMED).entrySet()) {
			UUID id = entry.getKey();
			long left = entry.getValue() - delta;
			ServerPlayer player = server.getPlayerList().getPlayer(id);
			if (player != null) {
				// Замерзающий игрок выглядит как в рыхлом снеге, а его фигуру сковывает лёд.
				FreezeVisuals.applyPowderFreeze(player);
				FreezeVisuals.ensureIceDisplay(player);
			}
			if (player != null && server.getTickCount() % settings.frozenParticleIntervalTicks == 0L) {
				Vec3 at = player.position().add(0.0, 1.0, 0.0);
				ServerLevel level = player.level() instanceof ServerLevel sl
						? sl : (eventLevel != null ? eventLevel : server.overworld());
				Fx.particles(level, at, Fx.particle(settings.frozenParticle, ParticleTypes.SNOWFLAKE),
						settings.frozenParticleCount, 0.35, 0.04);
			}
			if (left <= 0L) {
				DOOMED.remove(id);
				freezeDeath(id, server, config);
			} else {
				DOOMED.put(id, left);
			}
		}

		// Кат-сцена 0: включается только когда последний живой игрок уже скован льдом.
		UUID lastId = null;
		if (!PARTICIPANTS.isEmpty() && livingCount() == 1) {
			for (UUID id : PARTICIPANTS) {
				if (!DEAD.contains(id)) {
					lastId = id;
					break;
				}
			}
		}
		boolean lastInIce = false;
		if (lastId != null) {
			ServerPlayer lastTarget = server.getPlayerList().getPlayer(lastId);
			lastInIce = DOOMED.containsKey(lastId)
					|| (lastTarget != null && lastTarget.getTags().contains(FROZEN_TAG));
		}
		if (lastId != null && lastInIce) {
			if (!CutsceneController.lastStandActive
					|| !lastId.equals(CutsceneController.lastStandTargetId)) {
				CutsceneController.lastStandActive = true;
				CutsceneController.lastStandTick = 0L;
				CutsceneController.lastStandTargetId = lastId;
			}
		} else if (CutsceneController.lastStandActive) {
			CutsceneController.stopLastStand(server);
		}

		if (settings.showActionBar && hasText(settings.actionBarFormat)
				&& server.getTickCount() % config.general.actionBarIntervalTicks == 0L) {
			for (UUID id : PARTICIPANTS) {
				if (DEAD.contains(id)) {
					continue;
				}
				ServerPlayer player = server.getPlayerList().getPlayer(id);
				if (player == null) {
					continue;
				}
				double value = FROST.getOrDefault(id, settings.start);
				int percent = (int) Math.round(value);
				Component component = Texts.parse(settings.actionBarFormat
						.replace("{percent}", String.valueOf(percent))
						.replace("{name}", player.getScoreboardName()));
				player.displayClientMessage(component, true);
			}
		}

		if (!PARTICIPANTS.isEmpty() && livingCount() == 0) {
			CutsceneController.start(server, config);
			return;
		}
		LightOrbManager.tick(server, config, delta);
	}

	private static void doom(UUID id, MinecraftServer server, ModConfig config) {
		if (DEAD.contains(id) || DOOMED.containsKey(id)) {
			return;
		}
		DOOMED.put(id, config.frost.frozenDeathDelayTicks);
		ServerPlayer player = server.getPlayerList().getPlayer(id);
		if (player == null) {
			return;
		}
		if (!player.getTags().contains(FROZEN_TAG)) {
			freezePlayer(player, player.position());
		}
		if (hasText(config.frost.freezeMessage)) {
			player.displayClientMessage(Texts.parse(config.frost.freezeMessage), false);
		}
	}

	/**
	 * «Рассыпание» на 100%: игрок не проходит через экран смерти, а сразу
	 * становится наблюдателем. Иначе death-screen перекрывает кат-сцену.
	 */
	private static void freezeDeath(UUID id, MinecraftServer server, ModConfig config) {
		FREEZE_ANCHOR.remove(id);
		FreezeVisuals.removeIceDisplay(id);
		ServerPlayer player = server.getPlayerList().getPlayer(id);
		if (!DEAD.add(id)) {
			return;
		}
		if (player != null) {
			FreezeVisuals.clearPowderFreeze(player);
			lastFallenPos = player.position();
			Vec3 at = player.position().add(0.0, 1.0, 0.0);
			ServerLevel level = player.level() instanceof ServerLevel sl
					? sl : (eventLevel != null ? eventLevel : server.overworld());
			Fx.particles(level, at, Fx.particle(config.frost.deathParticle, ParticleTypes.WHITE_ASH),
					config.frost.deathParticleCount, 1.2, 0.1);
			Fx.sound(level, at, Fx.sound(config.frost.deathSound, SoundEvents.SNOW_GOLEM_DEATH),
					SoundSource.HOSTILE, config.frost.deathSoundVolume, config.frost.deathSoundPitch);
			player.removeTag(FROZEN_TAG);
			player.removeTag(SHOCK_TAG);
			player.setCamera(player);
			player.setGameMode(GameType.SPECTATOR);
			if (hasText(config.frost.spectatorMessage)) {
				player.displayClientMessage(Texts.parse(config.frost.spectatorMessage), false);
			}
			broadcast(server, config.frost.frozenDeathMessage.replace("{name}", player.getScoreboardName()));
		}
		applyDeathEffects(server, config);
	}

	static void finish(MinecraftServer server, ModConfig config) {
		ModConfig.Cutscene settings = config.cutscene;
		boolean kick = settings.kickAll;
		boolean ban = settings.banPlayers;
		String banText = plainText(settings.banReason);
		Component reason = hasText(settings.kickMessage)
				? Texts.parse(settings.kickMessage) : Component.literal(banText);
		List<ServerPlayer> toDisconnect = new ArrayList<>();
		try {
			if (ban) {
				var bans = server.getPlayerList().getBans();
				for (ServerPlayer player : new ArrayList<>(server.getPlayerList().getPlayers())) {
					if (isBanExempt(player, settings)) {
						continue;
					}
					try {
						bans.add(new UserBanListEntry(player.nameAndId(), null, "ZeroBossEvent", null, banText));
					} catch (Throwable t) {
						ZeroBossEvent.LOGGER.warn("Failed to ban {}", player.getScoreboardName(), t);
					}
					toDisconnect.add(player);
				}
			}
			if (kick) {
				for (ServerPlayer player : new ArrayList<>(server.getPlayerList().getPlayers())) {
					if (!toDisconnect.contains(player)) {
						toDisconnect.add(player);
					}
				}
			}
		} finally {
			cleanup(server, !kick);
		}
		for (ServerPlayer player : toDisconnect) {
			if (player.connection != null) {
				player.connection.disconnect(reason);
			}
		}
	}

	private static boolean isBanExempt(ServerPlayer player, ModConfig.Cutscene settings) {
		if (settings.banExemptPlayers == null) {
			return false;
		}
		String name = player.getScoreboardName();
		for (String exempt : settings.banExemptPlayers) {
			if (exempt != null && exempt.trim().equalsIgnoreCase(name)) {
				return true;
			}
		}
		return false;
	}

	private static String plainText(String raw) {
		if (!hasText(raw)) {
			return "";
		}
		return Texts.parse(raw).getString();
	}

	// ------------------------------------------------------------------
	// События, граница, утилиты
	// ------------------------------------------------------------------

	private static boolean allowDamage(LivingEntity entity, DamageSource source, float amount) {
		if (isWeaponLockActive()
				&& source.getEntity() instanceof ServerPlayer attacker
				&& source.getDirectEntity() == attacker
				&& isLockedWeaponStack(attacker.getMainHandItem())) {
			notifyWeaponLocked(attacker, ModConfig.get());
			return false;
		}
		if (isBoss(entity)) {
			// Во время появления и перехода фазы босс неуязвим: кат-сцена и рёв
			// не должны срываться случайным уроном.
			if (spawnIntroTicksLeft > 0 || spawnLandingPending || transitionTicksLeft > 0) {
				return false;
			}
			// Снеговик не должен тихо умирать от дождя, воды, лавы или падения.
			// Пропускаем только урон, за которым стоит атакующий (игрок, моб, снаряд).
			boolean allowed = source.getEntity() != null || source.getDirectEntity() != null;
			if (allowed && phase == Phase.BOSS && isMaceAttack(source)
					&& source.getEntity() instanceof ServerPlayer attacker) {
				queueMaceCounter(attacker, ModConfig.get().boss);
			}
			return allowed;
		}
		return !(ModConfig.get().frost.frozenInvulnerable && phase != Phase.IDLE
				&& entity instanceof ServerPlayer player
				&& player.getTags().contains(FROZEN_TAG));
	}

	private static void afterDeath(LivingEntity entity, DamageSource source) {
		if (!(entity instanceof ServerPlayer player) || phase == Phase.IDLE) {
			return;
		}
		UUID id = player.getUUID();
		if (!PARTICIPANTS.contains(id)) {
			return;
		}
		clearPlayerState(id, player);
		if (!DEAD.add(id)) {
			return;
		}
		lastFallenPos = player.position();
		player.setGameMode(GameType.SPECTATOR);
		if (hasText(ModConfig.get().frost.spectatorMessage)) {
			player.displayClientMessage(Texts.parse(ModConfig.get().frost.spectatorMessage), false);
		}
		PENDING_RESPAWN.add(id);
		applyDeathEffects(entity.level().getServer(), ModConfig.get());
	}

	private static void onDisconnect(ServerPlayer player, MinecraftServer server) {
		if (phase == Phase.IDLE) {
			return;
		}
		UUID id = player.getUUID();
		FREEZE_ANCHOR.remove(id);
		FreezeVisuals.removeIceDisplay(id);
		FreezeVisuals.clearPowderFreeze(player);
		PENDING_RESPAWN.remove(id);
		LAST_PLAYER_Y.remove(id);
		if (!PARTICIPANTS.contains(id)) {
			return;
		}
		// Ушедший игрок выбывает из ивента, иначе последний живой никогда не наступит.
		DEAD.add(id);
	}

	private static void onJoin(ServerPlayer player, MinecraftServer server) {
		UUID id = player.getUUID();
		if (isWeaponLockActive()) {
			applyWeaponLockToPlayer(player, weaponLockRemainingTicks > 0 ? weaponLockRemainingTicks : 1200);
		}
		if (phase == Phase.IDLE) {
			// Ивент мог закончиться, пока игрок был офлайн: снимаем «замороженные» теги,
			// иначе они навсегда давали бы неуязвимость.
			player.removeTag(FROZEN_TAG);
			player.removeTag(SHOCK_TAG);
			player.setCamera(player);
			return;
		}
		if (DEAD.contains(id)) {
			player.setGameMode(GameType.SPECTATOR);
			if (phase == Phase.CUTSCENE) {
				CutsceneController.prepareLateSpectator(server, player);
			}
			if (bar != null) {
				bar.removePlayer(player);
			}
			return;
		}
		if (!PARTICIPANTS.contains(id)) {
			if (phase == Phase.CUTSCENE) {
				PARTICIPANTS.add(id);
				DEAD.add(id);
				player.setGameMode(GameType.SPECTATOR);
				CutsceneController.prepareLateSpectator(server, player);
				return;
			}
			if (!ModConfig.get().general.includeJoiningPlayers || !isEligible(player)) {
				return;
			}
			PARTICIPANTS.add(id);
			FROST.put(id, ModConfig.get().frost.start);
			ORIGINAL_MODE.put(id, player.gameMode());
		}
		if (bar != null) {
			bar.addPlayer(player);
		}
		if (DOOMED.containsKey(id) || player.getTags().contains(FROZEN_TAG)) {
			// Игрок вышел, уже будучи скованным: возвращаем фиксацию на месте.
			freezePlayer(player, player.position());
		}
	}

	private static void applyDeathEffects(MinecraftServer server, ModConfig config) {
		if (server == null || phase != Phase.FROST) {
			return;
		}
		int survivors = 0;
		for (UUID id : PARTICIPANTS) {
			if (!DEAD.contains(id)) {
				survivors++;
			}
		}
		if (survivors <= 0) {
			return;
		}
		double reduction = config.frost.deathReductionPercent;
		double min = config.frost.min;
		for (UUID id : PARTICIPANTS) {
			if (DEAD.contains(id)) {
				continue;
			}
			FROST.compute(id, (key, value) ->
					Math.max(min, (value == null ? config.frost.start : value) - reduction));
		}
		broadcast(server, config.frost.deathReductionMessage
				.replace("{percent}", formatNumber(reduction)));
	}

	private static void freezePlayer(ServerPlayer player, Vec3 anchor) {
		UUID id = player.getUUID();
		player.addTag(FROZEN_TAG);
		player.setDeltaMovement(Vec3.ZERO);
		player.hurtMarked = true;
		FREEZE_ANCHOR.put(id, anchor);
		pin(player, anchor);
		FreezeVisuals.applyPowderFreeze(player);
		FreezeVisuals.ensureIceDisplay(player);
		if (player.level() instanceof ServerLevel level) {
			Vec3 at = anchor.add(0.0, 1.0, 0.0);
			Fx.particles(level, at, ParticleTypes.SNOWFLAKE, 30, 0.8, 0.04);
			Fx.particles(level, at, ParticleTypes.WHITE_ASH, 16, 0.6, 0.03);
			Fx.ring(level, anchor.add(0.0, 0.2, 0.0), 1.0, 18,
					ParticleTypes.SNOWFLAKE, 0.01);
			Fx.sound(level, at, SoundEvents.PLAYER_HURT_FREEZE,
					SoundSource.PLAYERS, 0.9f, 1.2f);
			Fx.sound(level, at, SoundEvents.GLASS_PLACE,
					SoundSource.BLOCKS, 1.4f, 1.4f);
		}
	}

	/** Отправляет позицию-фиксацию, сохраняя текущий взгляд игрока. */
	private static void pin(ServerPlayer player, Vec3 anchor) {
		if (player.connection == null) {
			return;
		}
		player.connection.teleport(
				new PositionMoveRotation(anchor, Vec3.ZERO, 0.0f, 0.0f), KEEP_ROTATION);
	}

	private static void enforceFreeze(MinecraftServer server) {
		if (FREEZE_ANCHOR.isEmpty()) {
			return;
		}
		for (Iterator<Map.Entry<UUID, Vec3>> iterator = FREEZE_ANCHOR.entrySet().iterator();
			 iterator.hasNext(); ) {
			Map.Entry<UUID, Vec3> entry = iterator.next();
			ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
			if (player == null) {
				continue;
			}
			if (!player.getTags().contains(FROZEN_TAG) || !player.isAlive()) {
				iterator.remove();
				FreezeVisuals.removeIceDisplay(entry.getKey());
				FreezeVisuals.clearPowderFreeze(player);
				continue;
			}
			if (player.getDeltaMovement().lengthSqr() > 1.0E-5) {
				player.setDeltaMovement(Vec3.ZERO);
			}
			Vec3 anchor = entry.getValue();
			if (player.position().distanceToSqr(anchor) > 0.0025) {
				pin(player, anchor);
			}
			// Постоянно поддерживаем эффект рыхлого снега и ледяной Block Display,
			// пока игрок заморожен (сервер сбрасывает isInPowderSnow каждый тик).
			FreezeVisuals.applyPowderFreeze(player);
			FreezeVisuals.ensureIceDisplay(player);
			if (server.getTickCount() % 4 == 0 && player.level() instanceof ServerLevel level) {
				Fx.ring(level, anchor.add(0.0, 0.2, 0.0), 0.85, 10,
						ParticleTypes.SNOWFLAKE, 0.01);
				Fx.particles(level, anchor.add(0.0, 1.0, 0.0),
						ParticleTypes.WHITE_ASH, 2, 0.25, 0.01);
			}
		}
	}


	private static void processRespawns(MinecraftServer server) {
		if (PENDING_RESPAWN.isEmpty()) {
			return;
		}
		for (Iterator<UUID> iterator = PENDING_RESPAWN.iterator(); iterator.hasNext(); ) {
			UUID id = iterator.next();
			ServerPlayer player = server.getPlayerList().getPlayer(id);
			if (player == null) {
				iterator.remove();
				continue;
			}
			if (player.isAlive() && !player.isDeadOrDying()) {
				iterator.remove();
				if (PARTICIPANTS.contains(id) && !player.isSpectator()) {
					player.setGameMode(GameType.SPECTATOR);
				}
				continue;
			}
			iterator.remove();
			ServerPlayer respawned = server.getPlayerList().respawn(player, true, Entity.RemovalReason.KILLED);
			if (respawned == null) {
				continue;
			}
			respawned.setGameMode(GameType.SPECTATOR);
			respawned.removeTag(FROZEN_TAG);
			respawned.removeTag(SHOCK_TAG);
			respawned.setCamera(respawned);
			if (bar != null) {
				bar.addPlayer(respawned);
			}
			if (eventLevel != null) {
				Vec3 at = origin.add(0.0, 12.0, 0.0);
				respawned.teleportTo(eventLevel, at.x, at.y, at.z, Set.of(),
						respawned.getYRot(), respawned.getXRot(), true);
			}
			if (phase == Phase.CUTSCENE) {
				CutsceneController.prepareLateSpectator(server, respawned);
			}
		}
	}

	private static void clearPlayerState(UUID id, ServerPlayer player) {
		player.removeTag(FROZEN_TAG);
		player.removeTag(SHOCK_TAG);
		player.setCamera(player);
		FreezeVisuals.clearPowderFreeze(player);
		FreezeVisuals.removeIceDisplay(id);
		FREEZE_ANCHOR.remove(id);
		DOOMED.remove(id);
		SHOCKED.remove(id);
	}

	private static void clearState() {
		boss = null;
		hideBar();
		eventLevel = null;
		PARTICIPANTS.clear();
		DEAD.clear();
		SHOCKED.clear();
		PENDING_RESPAWN.clear();
		FROST.clear();
		DOOMED.clear();
		FREEZE_ANCHOR.clear();
		ORIGINAL_MODE.clear();
		resetCombatState();
		FreezeVisuals.clearIceDisplays();
		phaseTick = 0L;
		phase = Phase.IDLE;
	}

	/** Сброс всего состояния боя (фаз, приёмов, интро) без очистки участников. */
	private static void resetCombatState() {
		lastPlayerAnnounced = false;
		titleShown = false;
		attackCooldown = 0;
		spawnIntroTicksLeft = 0;
		spawnTitleShown = false;
		spawnLandingPending = false;
		attackCharging = false;
		ambientSoundCooldown = 0;
		lastBossPosition = Vec3.ZERO;
		repositionCooldown = 0;
		currentPhase = 1;
		transitionTicksLeft = 0;
		transitionTotalTicks = 0;
		// Первый спецприём — не сразу после приземления, а через несколько секунд боя.
		specialCooldown = 90;
		specialCycleIndex = 0;
		recoveryTicksLeft = 0;
		FROSTFALL_ZONES.clear();
		novaTicksLeft = 0;
		novaTotalTicks = 0;
		novaWaveTicksLeft = 0;
		novaCenter = Vec3.ZERO;
		dashTelegraphLeft = 0;
		dashTelegraphTotal = 0;
		dashTicksLeft = 0;
		dashDir = Vec3.ZERO;
		DASH_HIT.clear();
		blinkTicksLeft = 0;
		blinkTarget = null;
		blinkCooldown = 0;
		dashDistance = 0.0;
		phase3LightningCooldown = 80;
		introStrikesDone = 0;
		introRoarPlayed = false;
		landingAftermathTicks = 0;
		landingCenter = Vec3.ZERO;
		antiAirTicksLeft = 0;
		antiAirTotalTicks = 0;
		antiAirReactCooldown = 0;
		maceCounterCooldown = 0;
		maceSlamFxCooldown = 0;
		antiAirTargetId = null;
		PENDING_MACE_SLAM.clear();
		MACE_PIN_TICKS.clear();
		MACE_COMBO_COUNT.clear();
		MACE_COMBO_RESET_TICK.clear();
		LAST_PLAYER_Y.clear();
		lastFallenPos = Vec3.ZERO;
		LightOrbManager.clear(null);
		CutsceneController.resetState();
	}

	/** Сброс анти-воздушного приёма при переходе в кат-сцену. */
	static void clearAbilitiesForCutscene() {
		antiAirTicksLeft = 0;
		antiAirTotalTicks = 0;
		antiAirReactCooldown = 0;
		maceCounterCooldown = 0;
		maceSlamFxCooldown = 0;
		antiAirTargetId = null;
		PENDING_MACE_SLAM.clear();
		MACE_PIN_TICKS.clear();
		MACE_COMBO_COUNT.clear();
		MACE_COMBO_RESET_TICK.clear();
		LAST_PLAYER_Y.clear();
	}

	/** Экстренно прервать текущий приём (волна, смерть босса, смена фазы). */
	private static void cancelAbilities() {
		FROSTFALL_ZONES.clear();
		novaTicksLeft = 0;
		novaWaveTicksLeft = 0;
		recoveryTicksLeft = 0;
		dashTicksLeft = 0;
		dashTelegraphLeft = 0;
		dashDir = Vec3.ZERO;
		dashDistance = 0.0;
		DASH_HIT.clear();
		blinkTicksLeft = 0;
		blinkTarget = null;
		antiAirTicksLeft = 0;
		antiAirTotalTicks = 0;
		antiAirReactCooldown = 0;
		maceCounterCooldown = 0;
		maceSlamFxCooldown = 0;
		antiAirTargetId = null;
		PENDING_MACE_SLAM.clear();
		MACE_PIN_TICKS.clear();
		MACE_COMBO_COUNT.clear();
		MACE_COMBO_RESET_TICK.clear();
		LAST_PLAYER_Y.clear();
		transitionTicksLeft = 0;
		attackCharging = false;
		if (boss != null) {
			boss.setNoGravity(false);
			boss.getNavigation().stop();
			boss.setDeltaMovement(Vec3.ZERO);
			boss.hurtMarked = true;
		}
	}

	private static boolean bossAlive() {
		return boss != null && boss.isAlive() && !boss.isRemoved();
	}

	private static boolean isEligible(ServerPlayer player) {
		ModConfig.General settings = ModConfig.get().general;
		if (player == null || !player.isAlive()) {
			return false;
		}
		if (settings.skipSpectator && player.isSpectator()) {
			return false;
		}
		return !(settings.skipCreative && player.isCreative());
	}

	private static int livingCount() {
		int count = 0;
		for (UUID id : PARTICIPANTS) {
			if (!DEAD.contains(id)) {
				count++;
			}
		}
		return count;
	}

	/**
	 * Движение босса: он не стоит столбом, но и не убегает от игрока. Пока игрок
	 * в зоне броска, босс раз в 6–9 секунд лениво переступает вбок по дуге вокруг
	 * игрока (не дальше 3 блоков за шаг). Шаг назад босс делает, только если игрок
	 * совсем вплотную (ближе boss.retreatDistance; 0 — никогда). За убежавшим или
	 * скрывшимся игроком идёт спокойным шагом.
	 */
	private static void updateBossMovement(MinecraftServer server, ModConfig config, ServerLevel level) {
		if (boss == null || !boss.isAlive()) {
			return;
		}
		repositionCooldown = Math.max(0, repositionCooldown - 5);
		ServerPlayer focus = nearestTarget(level, boss.position(), config.boss.aggroRadius);
		if (focus == null) {
			boss.getNavigation().stop();
			return;
		}

		boss.getLookControl().setLookAt(focus, 50.0f, 50.0f);

		double distance = boss.distanceTo(focus);
		double preferred = Math.max(2.0, Math.min(config.boss.preferredRange, config.boss.attackRadius));
		double tooFar = Math.max(preferred * 1.4, preferred + 4.0);
		double tooClose = Math.max(0.0, Math.min(config.boss.retreatDistance, preferred));
		boolean sight = boss.hasLineOfSight(focus);

		if (!sight || distance > tooFar) {
			// Нет линии огня или игрок убежал — идём за ним спокойным шагом.
			boss.getNavigation().moveTo(focus, 1.0);
		} else if (tooClose > 0.0 && distance < tooClose) {
			// Игрок совсем вплотную: короткий шаг назад, но не мгновенная реакция.
			if (repositionCooldown > 15) {
				repositionCooldown = 15;
			}
			if (repositionCooldown <= 0) {
				double dx = boss.getX() - focus.getX();
				double dz = boss.getZ() - focus.getZ();
				double length = Math.sqrt(dx * dx + dz * dz);
				if (length < 1.0E-4) {
					dx = 1.0;
					dz = 0.0;
					length = 1.0;
				}
				double step = Math.min(4.0, Math.max(2.0, preferred - distance + 1.5));
				boss.getNavigation().moveTo(
						boss.getX() + dx / length * step, boss.getY(),
						boss.getZ() + dz / length * step, 1.0);
				repositionCooldown = 25;
			}
		} else if (repositionCooldown <= 0) {
			// Лёгкий шаг вбок по дуге вокруг игрока: босс не мишень-столб,
			// но и не убегает — смещается всего на пару блоков.
			double dx = boss.getX() - focus.getX();
			double dz = boss.getZ() - focus.getZ();
			double length = Math.sqrt(dx * dx + dz * dz);
			if (length < 1.0E-4) {
				dx = 0.0;
				dz = 1.0;
				length = 1.0;
			}
			double nx = dx / length;
			double nz = dz / length;
			double angle = (level.random.nextBoolean() ? 1.0 : -1.0)
					* (0.35 + level.random.nextDouble() * 0.3);
			double cos = Math.cos(angle);
			double sin = Math.sin(angle);
			double rx = nx * cos - nz * sin;
			double rz = nx * sin + nz * cos;
			double radius = Math.max(2.0, Math.min(preferred, distance));
			double stepX = focus.getX() + rx * radius - boss.getX();
			double stepZ = focus.getZ() + rz * radius - boss.getZ();
			double stepLength = Math.sqrt(stepX * stepX + stepZ * stepZ);
			if (stepLength > 3.0) {
				stepX = stepX / stepLength * 3.0;
				stepZ = stepZ / stepLength * 3.0;
			}
			boss.getNavigation().moveTo(
					boss.getX() + stepX, boss.getY(), boss.getZ() + stepZ, 0.7);
			// Следующий шаг через 6–9 секунд.
			repositionCooldown = 120 + level.random.nextInt(60);
		}

		// Если упёрлись в препятствие, а цель выше — прыгаем.
		if (boss.horizontalCollision && focus.getY() > boss.getY() + 0.5 && distance > 3.0) {
			boss.getJumpControl().jump();
		}
		// Навигация не нашла путь — идём напрямую, чтобы босс не застревал.
		if (boss.getNavigation().isDone() && distance > tooFar && sight) {
			boss.getMoveControl().setWantedPosition(focus.getX(), focus.getY(), focus.getZ(), 1.0);
		}
	}

	private static boolean isAttackable(ServerPlayer player) {
		return player.isAlive() && !player.isSpectator() && player.gameMode() == GameType.SURVIVAL;
	}

	/**
	 * Ближайший живой Survival-игрок в радиусе — цель для движения и взгляда.
	 * Снежки при этом летят во всех видимых игроков в радиусе атаки.
	 */
	private static ServerPlayer nearestTarget(ServerLevel level, Vec3 origin, double radius) {
		ServerPlayer nearest = null;
		double best = radius * radius;
		for (ServerPlayer player : level.players()) {
			if (!isAttackable(player)) {
				continue;
			}
			double distance = player.distanceToSqr(origin);
			if (distance < best) {
				best = distance;
				nearest = player;
			}
		}
		return nearest;
	}

	/** Число без лишних нулей: 75.0 → «75», 7.5 → «7.5». */
	private static String formatNumber(double value) {
		if (Math.abs(value - Math.rint(value)) < 1.0E-6) {
			return String.valueOf((long) Math.rint(value));
		}
		return String.format(java.util.Locale.ROOT, "%.1f", value);
	}

	private static boolean isBoss(Entity entity) {
		return entity instanceof SnowGolem && entity.getTags().contains(BOSS_TAG);
	}

	private static Vec3 spawnPosition(ServerLevel level) {
		BlockPos spawn = level.getRespawnData().pos();
		return new Vec3(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5);
	}

	private static SnowGolem spawnBoss(ServerLevel level) {
		ModConfig.Boss settings = ModConfig.get().boss;
		SnowGolem golem = new SnowGolem(EntityType.SNOW_GOLEM, level);
		boolean intro = spawnIntroTicksLeft > 0;
		// С интро босс висит высоко и опускается; без интро появляется у земли.
		double y = intro
				? Math.min(origin.y + settings.spawnHeight, level.getMaxY() - 8.0)
				: origin.y + 0.2;
		golem.snapTo(origin.x, y, origin.z, 0.0f, 0.0f);
		golem.setNoGravity(intro);
		golem.setDeltaMovement(Vec3.ZERO);
		golem.setPumpkin(settings.pumpkinHead);
		golem.setPersistenceRequired();
		if (hasText(settings.name)) {
			golem.setCustomName(Texts.parse(settings.name));
			golem.setCustomNameVisible(true);
		} else {
			golem.setCustomNameVisible(false);
		}
		golem.addTag(BOSS_TAG);
		setAttribute(golem, Attributes.MAX_HEALTH, settings.health);
		golem.setHealth((float) settings.health);
		setAttribute(golem, Attributes.SCALE, settings.scale);
		setAttribute(golem, Attributes.MOVEMENT_SPEED, settings.movementSpeed);
		setAttribute(golem, Attributes.FOLLOW_RANGE, settings.aggroRadius);
		// Босса нельзя отпихнуть обычными ударами.
		setAttribute(golem, Attributes.KNOCKBACK_RESISTANCE, 1.0);
		stripAi(golem);
		if (!level.addFreshEntity(golem)) {
			return null;
		}
		golem.refreshDimensions();
		Fx.particles(level, golem.position().add(0.0, 1.0, 0.0),
				Fx.particle(settings.spawnParticle, ParticleTypes.SNOWFLAKE),
				settings.spawnParticleCount, 0.8, 0.05);
		Fx.sound(level, golem.position(), Fx.sound(settings.spawnSound, SoundEvents.SNOW_GOLEM_AMBIENT),
				SoundSource.HOSTILE, settings.spawnSoundVolume, settings.spawnSoundPitch);
		lastBossPosition = golem.position();
		return golem;
	}

	private static void setAttribute(SnowGolem golem,
									 net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute,
									 double value) {
		AttributeInstance instance = golem.getAttribute(attribute);
		if (instance != null) {
			instance.setBaseValue(value);
		}
	}

	private static void stripAi(SnowGolem golem) {
		try {
			MobAccessor accessor = (MobAccessor) golem;
			accessor.zeroboss$goalSelector().removeAllGoals(goal -> true);
			accessor.zeroboss$targetSelector().removeAllGoals(goal -> true);
		} catch (RuntimeException exception) {
			ZeroBossEvent.LOGGER.error("Не удалось отключить ванильный ИИ снеговика", exception);
		}
	}

	// ------------------------------------------------------------------
	// Граница мира
	// ------------------------------------------------------------------

	private static ServerLevel borderLevel(MinecraftServer server) {
		return eventLevel != null ? eventLevel : server.overworld();
	}

	private static void snapshotBorder(MinecraftServer server) {
		WorldBorder border = borderLevel(server).getWorldBorder();
		borderSnapshot = new BorderSnapshot(border.getSize(), border.getCenterX(), border.getCenterZ(),
				border.getDamagePerBlock(), border.getWarningBlocks(), border.getWarningTime());
	}

	private static void startBorder(MinecraftServer server) {
		ModConfig.Border settings = ModConfig.get().border;
		if (!settings.enabled || borderSnapshot == null) {
			return;
		}
		WorldBorder border = borderLevel(server).getWorldBorder();
		double centerX = settings.centerOnSender ? origin.x : settings.centerX;
		double centerZ = settings.centerOnSender ? origin.z : settings.centerZ;
		border.setCenter(centerX, centerZ);
		border.setSize(settings.initialSize);
		border.setDamagePerBlock(settings.damagePerBlock);
		border.setWarningBlocks(settings.warningBlocks);
		border.setWarningTime(settings.warningTime);
		// В 1.21.11 время lerp задаётся в тиках (MovingBorderExtent.update уменьшает на 1 за тик).
		border.lerpSizeBetween(settings.initialSize, settings.finalSize, settings.durationTicks, 0L);
	}

	private static void restoreBorder(MinecraftServer server) {
		if (borderSnapshot == null) {
			return;
		}
		if (ModConfig.get().general.restoreWorldBorder) {
			WorldBorder border = borderLevel(server).getWorldBorder();
			border.setSize(borderSnapshot.size());
			border.setCenter(borderSnapshot.centerX(), borderSnapshot.centerZ());
			border.setDamagePerBlock(borderSnapshot.damage());
			border.setWarningBlocks(borderSnapshot.warningBlocks());
			border.setWarningTime(borderSnapshot.warningTime());
		}
		borderSnapshot = null;
	}

	// ------------------------------------------------------------------
	// Интерфейс
	// ------------------------------------------------------------------

	static void showTitle(MinecraftServer server, String titleRaw, String subtitleRaw,
								  int fadeIn, int stay, int fadeOut) {
		boolean hasTitle = hasText(titleRaw);
		boolean hasSubtitle = hasText(subtitleRaw);
		if (!hasTitle && !hasSubtitle) {
			return;
		}
		Component title = hasTitle ? Texts.parse(titleRaw) : Component.empty();
		Component subtitle = hasSubtitle ? Texts.parse(subtitleRaw) : null;
		ClientboundSetTitlesAnimationPacket timing = new ClientboundSetTitlesAnimationPacket(
				Math.max(0, fadeIn), Math.max(0, stay), Math.max(0, fadeOut));
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (player.connection == null) {
				continue;
			}
			player.connection.send(timing);
			player.connection.send(new ClientboundSetTitleTextPacket(title));
			if (subtitle != null) {
				player.connection.send(new ClientboundSetSubtitleTextPacket(subtitle));
			}
		}
	}

	/** Короткое сообщение над хотбаром — не засоряет чат во время боя. */
	private static void actionBar(ServerPlayer player, String raw) {
		if (player == null || player.connection == null || !hasText(raw)) {
			return;
		}
		player.displayClientMessage(Texts.parse(raw), true);
	}

	private static void openBar(MinecraftServer server) {
		hideBar();
		ModConfig.Boss settings = ModConfig.get().boss;
		if (!settings.showBar) {
			return;
		}
		BossEvent.BossBarColor color = parseBarColor(settings.barColor, BossEvent.BossBarColor.BLUE);
		bar = new ServerBossEvent(Texts.parse(settings.barTitle), color, BossEvent.BossBarOverlay.PROGRESS);
		bar.setVisible(true);
		bar.setProgress(1.0f);
		bar.setDarkenScreen(settings.barDarkenScreen);
		bar.setCreateWorldFog(settings.barWorldFog);
		bar.setPlayBossMusic(false);
		bar.setOverlay(BossEvent.BossBarOverlay.PROGRESS);
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			bar.addPlayer(player);
		}
	}

	static void hideBar() {
		if (bar != null) {
			bar.setVisible(false);
			bar.removeAllPlayers();
			bar = null;
		}
	}

	static void broadcast(MinecraftServer server, String raw) {
		if (!hasText(raw)) {
			return;
		}
		Component component = Texts.parse(raw);
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			player.sendSystemMessage(component);
		}
	}

	/** Пустой текст в конфиге означает «сообщение не отправлять». */
	private static boolean hasText(String raw) {
		return raw != null && !raw.isBlank();
	}

	/**
	 * После падения сервера состояние ивента не сохраняется, а сам босс —
	 * persistent. Убираем «осиротевшего» снеговика, иначе он навсегда останется
	 * в мире с тегом ивента.
	 */
	private static void removeOrphanBosses(MinecraftServer server) {
		for (ServerLevel level : server.getAllLevels()) {
			List<Entity> orphans = new ArrayList<>();
			for (Entity entity : level.getAllEntities()) {
				if (isBoss(entity) || entity.getTags().contains(CutsceneController.CAMERA_TAG)
						|| LightOrbManager.isOrbEntity(entity)) {
					orphans.add(entity);
				}
			}
			for (Entity entity : orphans) {
				entity.discard();
			}
		}
	}

	private static void cleanup(MinecraftServer server, boolean allowRestoreModes) {
		CutsceneController.release(server);
		LightOrbManager.clear(server);
		AudioPlayerBridge.stop();
		CutsceneController.revealCutsceneSpectators(server);
		FreezeVisuals.clearFreezeVisuals(server);
		boolean restoreModes = allowRestoreModes && ModConfig.get().general.restoreGameModeOnStop;
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			UUID id = player.getUUID();
			player.removeTag(FROZEN_TAG);
			player.removeTag(SHOCK_TAG);
			player.setCamera(player);
			if (restoreModes && ORIGINAL_MODE.containsKey(id) && player.isSpectator()) {
				GameType mode = ORIGINAL_MODE.get(id);
				if (mode != null && mode != GameType.SPECTATOR) {
					player.setGameMode(mode);
				}
			}
		}
		if (boss != null) {
			boss.discard();
		}
		restoreWeather();
		PENDING_ITEM_COOLDOWNS.clear();
		if (!weaponLockManual && isWeaponLockActive()) {
			clearWeaponLock(server, false);
		}
		restoreBorder(server);
		clearState();
		// После снятия кат-сцены возвращаем игрокам видимость друг друга.
		CutsceneController.refreshPlayerTracking(server);
	}

	// ------------------------------------------------------------------
	// Погода на время ивента
	// ------------------------------------------------------------------

	private static void snapshotWeather(ServerLevel level) {
		if (level == null || weatherSnapshotSaved) {
			return;
		}
		savedRaining = level.isRaining();
		savedThundering = level.isThundering();
		weatherSnapshotSaved = true;
		weatherRefreshCooldown = 100;
	}

	private static void applyThunderWeather(ServerLevel level) {
		if (level == null) {
			return;
		}
		level.setWeatherParameters(0, 6000, true, true);
		weatherRefreshCooldown = 100;
	}

	private static void tickThunderWeather(ModConfig config) {
		if (!config.general.thunderWeather || eventLevel == null) {
			return;
		}
		if (--weatherRefreshCooldown <= 0 || !eventLevel.isRaining() || !eventLevel.isThundering()) {
			applyThunderWeather(eventLevel);
		}
	}

	private static void restoreWeather() {
		if (!weatherSnapshotSaved) {
			return;
		}
		if (eventLevel != null) {
			int clearTime = savedRaining ? 0 : 6000;
			int rainTime = savedRaining ? 6000 : 0;
			eventLevel.setWeatherParameters(clearTime, rainTime, savedRaining, savedThundering);
		}
		weatherSnapshotSaved = false;
		savedRaining = false;
		savedThundering = false;
		weatherRefreshCooldown = 0;
	}

	// ------------------------------------------------------------------
	// Блокировка оружия (Phase.BOSS / команды) и кулдауны Phase.FROST
	// ------------------------------------------------------------------

	public static String lockWeapons(MinecraftServer server) {
		ModConfig config = ModConfig.get();
		int durationSeconds = Math.max(0, config.boss.weaponLockDurationSeconds);
		int durationTicks = durationSeconds > 0 ? durationSeconds * 20 : -1;
		activateWeaponLock(server, config, durationTicks, true);
		return config.messages.lockWeaponsReply;
	}

	public static String unlockWeapons(MinecraftServer server) {
		ModConfig config = ModConfig.get();
		clearWeaponLock(server, true);
		return config.messages.unlockWeaponsReply;
	}

	private static boolean isWeaponLockActive() {
		return weaponLockRemainingTicks > 0 || weaponLockRemainingTicks == -1;
	}

	private static void ensureLockedItemsCache(ModConfig.Boss settings) {
		List<String> source = settings.weaponLockItems == null ? List.of() : settings.weaponLockItems;
		if (source.equals(cachedLockedItemIds)) {
			return;
		}
		cachedLockedItemIds = new ArrayList<>(source);
		CACHED_LOCKED_ITEMS.clear();
		CACHED_LOCKED_GROUPS.clear();
		for (String raw : source) {
			if (raw == null || raw.isBlank()) {
				continue;
			}
			Identifier id = Identifier.tryParse(raw.trim());
			if (id == null) {
				continue;
			}
			BuiltInRegistries.ITEM.getOptional(id).ifPresent(item -> {
				CACHED_LOCKED_ITEMS.add(item);
				CACHED_LOCKED_GROUPS.add(id);
			});
		}
	}

	private static boolean isLockedWeaponStack(ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return false;
		}
		ensureLockedItemsCache(ModConfig.get().boss);
		return CACHED_LOCKED_ITEMS.contains(stack.getItem());
	}

	private static void activateWeaponLock(MinecraftServer server, ModConfig config,
			int durationTicks, boolean manual) {
		ensureLockedItemsCache(config.boss);
		if (CACHED_LOCKED_GROUPS.isEmpty()) {
			return;
		}
		weaponLockManual = manual;
		weaponLockRemainingTicks = durationTicks;
		weaponLockRefreshTicks = 100;
		weaponLockIntervalTicks = Math.max(20, config.boss.weaponLockIntervalSeconds * 20);
		int visualTicks = durationTicks > 0 ? durationTicks : 1200;
		var sound = Fx.sound(config.boss.weaponLockSound, SoundEvents.RESPAWN_ANCHOR_DEPLETE.value());
		var particle = Fx.particle(config.boss.weaponLockParticle, ParticleTypes.SNOWFLAKE);
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			applyWeaponLockToPlayer(player, visualTicks);
			if (player.level() instanceof ServerLevel sl) {
				Fx.sound(sl, player.position(), sound, SoundSource.HOSTILE,
						config.boss.weaponLockSoundVolume, config.boss.weaponLockSoundPitch);
				Fx.particles(sl, player.position().add(0.0, 1.0, 0.0), particle,
						config.boss.weaponLockParticleCount, 0.65, 0.08);
			}
		}
		String secondsLabel = durationTicks > 0
				? String.valueOf(Math.max(1, (durationTicks + 19) / 20))
				: "∞";
		if (hasText(config.messages.weaponLockMessage)) {
			broadcast(server, config.messages.weaponLockMessage.replace("{seconds}", secondsLabel));
		}
	}

	private static void applyWeaponLockToPlayer(ServerPlayer player, int ticks) {
		if (player == null || ticks <= 0) {
			return;
		}
		ensureLockedItemsCache(ModConfig.get().boss);
		ItemCooldowns cooldowns = player.getCooldowns();
		for (Item item : CACHED_LOCKED_ITEMS) {
			ItemStack stack = new ItemStack(item);
			Identifier group = cooldowns.getCooldownGroup(stack);
			cooldowns.addCooldown(group, ticks);
		}
	}

	private static void removeWeaponLockFromPlayer(ServerPlayer player) {
		if (player == null) {
			return;
		}
		ensureLockedItemsCache(ModConfig.get().boss);
		ItemCooldowns cooldowns = player.getCooldowns();
		for (Item item : CACHED_LOCKED_ITEMS) {
			ItemStack stack = new ItemStack(item);
			Identifier group = cooldowns.getCooldownGroup(stack);
			cooldowns.removeCooldown(group);
		}
		for (Identifier group : CACHED_LOCKED_GROUPS) {
			cooldowns.removeCooldown(group);
		}
	}

	private static void clearWeaponLock(MinecraftServer server, boolean announce) {
		boolean wasActive = isWeaponLockActive();
		weaponLockManual = false;
		weaponLockRemainingTicks = 0;
		weaponLockRefreshTicks = 0;
		WEAPON_LOCK_NOTICE_TICK.clear();
		ModConfig config = ModConfig.get();
		weaponLockIntervalTicks = Math.max(20, config.boss.weaponLockIntervalSeconds * 20);
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			removeWeaponLockFromPlayer(player);
		}
		if (announce && wasActive && hasText(config.messages.weaponUnlockMessage)) {
			broadcast(server, config.messages.weaponUnlockMessage);
		}
	}

	private static void tickWeaponLock(MinecraftServer server, ModConfig config) {
		if (isWeaponLockActive()) {
			if (weaponLockRemainingTicks > 0) {
				weaponLockRemainingTicks--;
				if (weaponLockRemainingTicks <= 0) {
					clearWeaponLock(server, true);
					return;
				}
			} else if (--weaponLockRefreshTicks <= 0) {
				// Бессрочная ручная блокировка — поддерживаем активный визуальный кулдаун.
				weaponLockRefreshTicks = 100;
				for (ServerPlayer player : server.getPlayerList().getPlayers()) {
					applyWeaponLockToPlayer(player, 1200);
				}
			}
			// Раз в секунду показываем actionbar только игрокам, держащим заблокированное оружие.
			if (server.getTickCount() % 20 == 0 && phase != Phase.CUTSCENE
					&& hasText(config.messages.weaponLockedActionBar)) {
				for (ServerPlayer player : server.getPlayerList().getPlayers()) {
					if (isLockedWeaponStack(player.getMainHandItem())
							|| isLockedWeaponStack(player.getOffhandItem())) {
						notifyWeaponLocked(player, config);
					}
				}
			}
			return;
		}
		// Автоматическая блокировка запускается только во время активного боя (Phase.BOSS).
		if (phase != Phase.BOSS || !config.boss.weaponLockEnabled
				|| spawnIntroTicksLeft > 0 || spawnLandingPending) {
			return;
		}
		ensureLockedItemsCache(config.boss);
		if (CACHED_LOCKED_GROUPS.isEmpty()) {
			return;
		}
		if (weaponLockIntervalTicks <= 0) {
			weaponLockIntervalTicks = Math.max(20, config.boss.weaponLockIntervalSeconds * 20);
		}
		if (--weaponLockIntervalTicks <= 0) {
			int durationSeconds = Math.max(0, config.boss.weaponLockDurationSeconds);
			int durationTicks = durationSeconds > 0 ? durationSeconds * 20 : -1;
			activateWeaponLock(server, config, durationTicks, false);
		}
	}

	private static void notifyWeaponLocked(ServerPlayer player, ModConfig config) {
		if (player == null || !hasText(config.messages.weaponLockedActionBar)) {
			return;
		}
		long now = player.level().getGameTime();
		Long prev = WEAPON_LOCK_NOTICE_TICK.get(player.getUUID());
		if (prev != null && now - prev < 15L) {
			return;
		}
		WEAPON_LOCK_NOTICE_TICK.put(player.getUUID(), now);
		String secondsLabel = weaponLockRemainingTicks > 0
				? String.valueOf(Math.max(1, (weaponLockRemainingTicks + 19) / 20))
				: "∞";
		actionBar(player, config.messages.weaponLockedActionBar.replace("{seconds}", secondsLabel));
	}

	private static void scheduleFrostItemCooldown(ServerPlayer player, ItemStack stack, ModConfig.Frost frost) {
		if (player == null || stack == null || stack.isEmpty()) {
			return;
		}
		double seconds;
		if (stack.is(Items.WIND_CHARGE)) {
			seconds = frost.windChargeCooldownSeconds;
		} else if (stack.is(Items.FIREWORK_ROCKET)) {
			seconds = frost.fireworkCooldownSeconds;
		} else {
			return;
		}
		if (seconds <= 0.0) {
			return;
		}
		int ticks = Math.max(1, (int) Math.round(seconds * 20.0));
		Identifier group = player.getCooldowns().getCooldownGroup(stack);
		PENDING_ITEM_COOLDOWNS
				.computeIfAbsent(player.getUUID(), ignored -> new HashMap<>())
				.put(group, ticks);
	}

	private static void processPendingItemCooldowns(MinecraftServer server) {
		if (PENDING_ITEM_COOLDOWNS.isEmpty()) {
			return;
		}
		for (Map.Entry<UUID, Map<Identifier, Integer>> entry : PENDING_ITEM_COOLDOWNS.entrySet()) {
			ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
			if (player == null) {
				continue;
			}
			ItemCooldowns cooldowns = player.getCooldowns();
			for (Map.Entry<Identifier, Integer> cd : entry.getValue().entrySet()) {
				cooldowns.addCooldown(cd.getKey(), cd.getValue());
			}
		}
		PENDING_ITEM_COOLDOWNS.clear();
	}

}
