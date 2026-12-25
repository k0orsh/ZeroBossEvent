package dev.zeroboss.zeroevent.event;

import dev.zeroboss.zeroevent.config.ModConfig;
import dev.zeroboss.zeroevent.util.Fx;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Пошаговая заморозка мира во время кат-сцены.
 *
 * <p>Особенности реализации:</p>
 * <ul>
 *   <li><strong>Расходящийся круг от центра игрока:</strong> режим {@code surface}
 *       (и старый {@code waypoints}) обходит блоки концентрическими кольцами
 *       {@code r = 0, 1, 2, ...} с нулевыми пропусками, нулевыми дублями и памятью O(1).</li>
 *   <li><strong>Безопасная замена без выпадения предметов:</strong> все вызовы
 *       {@code setBlock} используют флаги
 *       {@code UPDATE_CLIENTS | UPDATE_KNOWN_SHAPE | UPDATE_SUPPRESS_DROPS},
 *       не трогают блоки с {@code BlockEntity} и (при включённом
 *       {@code freezeRemoveFragileCover}) бесшумно очищают хрупкий покров над точкой
 *       (листву на земле, траву, цветы, слои снега), чтобы они не дропали предметы.</li>
 *   <li><strong>Жёсткий бюджет времени на тик:</strong> по умолчанию 3 мс
 *       ({@code cutscene.freezeBudgetMs}), неблокирующий доступ к чанкам через
 *       {@link ServerChunkCache#getChunkNow(int, int)} (безопасно для C2ME и Lithium).</li>
 * </ul>
 */
final class CutsceneFreeze {
	/** Флаги замены блоков: обновить клиента, пропустить соседей, подавить дроп и побочные эффекты BlockEntity. */
	private static final int FREEZE_SET_BLOCK_FLAGS =
			Block.UPDATE_CLIENTS
					| Block.UPDATE_KNOWN_SHAPE
					| Block.UPDATE_SUPPRESS_DROPS
					| Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS;

	/** Радиус вокруг траектории камеры, который fill-заморозка не засыпает. */
	private static final double CAMERA_FREEZE_CLEARANCE = 2.0;
	/** Жёсткий потолок блоков fill-заморозки за один тик. */
	private static final int FILL_FREEZE_MAX_BATCH = 1024;
	/** Максимум блоков в очереди fill-заморозки: сканирование ждёт, пока очередь разгрузится. */
	private static final int FILL_FREEZE_MAX_QUEUE = 8192;
	/** Максимум отложенных незагруженных чанков для повторного обхода. */
	private static final int MAX_PENDING_CHUNKS = 4096;
	/** Потолок колонок surface-заморозки за один тик (дальше решает бюджет времени). */
	private static final int SURFACE_MAX_COLUMNS_PER_TICK = 2048;
	/** Интервал проверки дедлайна (в шагах цикла). */
	private static final int DEADLINE_CHECK_MASK = 15;
	/** Бюджет по умолчанию (если в конфиге некорректное значение). */
	private static final long DEFAULT_BUDGET_NANOS = 3_000_000L;

	private record FreezeChunk(int chunkX, int chunkZ, double distanceSq) {
	}

	// --- Общее состояние заморозки ---
	private static int shotFreezeShot = -1;
	private static boolean waypointModeActive;
	private static final List<Block> palette = new ArrayList<>();
	private static List<String> lastPaletteIds;
	private static final BlockState AIR_STATE = Blocks.AIR.defaultBlockState();

	// --- surface / waypoints: концентрические кольца O(1) по памяти ---
	private static boolean surfaceReady;
	private static double surfaceCenterExactX;
	private static double surfaceCenterExactZ;
	private static int surfaceCenterX;
	private static int surfaceCenterZ;
	private static int surfaceMaxRing;
	private static double surfaceRadiusSq;
	private static int surfaceRing;
	private static int surfaceRingDx;
	private static int surfaceRingDz;
	private static int surfaceRingDzMax;
	private static boolean surfaceRingDzInit;
	private static int surfaceLayers = 1;
	private static boolean surfaceRequireAirNeighbor = true;
	private static boolean surfaceLargeShot;

	// Отложенные незагруженные чанки для surface-режима (без линейного поиска O(N)).
	private static final Deque<Long> pendingSurfaceChunks = new ArrayDeque<>();
	private static final Set<Long> pendingSurfaceChunkKeys = new HashSet<>();
	private static boolean pendingChunkActive;
	private static int pendingChunkX;
	private static int pendingChunkZ;
	private static int pendingChunkCol;
	private static LevelChunk pendingChunkRef;

	// Кэш последнего проверенного чанка в рамках одного тика.
	private static int tickCacheChunkX;
	private static int tickCacheChunkZ;
	private static boolean tickCacheValid;
	private static LevelChunk tickCacheChunk;

	// Переиспользуемые мутабельные координаты (ноль аллокаций в циклах).
	private static final BlockPos.MutableBlockPos MUT_POS = new BlockPos.MutableBlockPos();
	private static final BlockPos.MutableBlockPos MUT_ABOVE = new BlockPos.MutableBlockPos();
	private static final BlockPos.MutableBlockPos MUT_ABOVE2 = new BlockPos.MutableBlockPos();
	private static final BlockPos.MutableBlockPos MUT_NEIGHBOR = new BlockPos.MutableBlockPos();

	// --- fill: возобновляемое сканирование сферы по чанкам ---
	private static double fillCenterX;
	private static double fillCenterY;
	private static double fillCenterZ;
	private static final List<FreezeChunk> fillChunks = new ArrayList<>();
	private static int fillChunkCursor;
	private static final Deque<FreezeChunk> fillPendingChunks = new ArrayDeque<>();
	private static final Set<Long> fillPendingKeys = new HashSet<>();
	private static final Deque<BlockPos> fillQueue = new ArrayDeque<>();
	private static boolean fillScanActive;
	private static LevelChunk fillScanChunk;
	private static int fillScanX;
	private static int fillScanZ;
	private static int fillScanY;
	private static int fillScanYTo;
	private static boolean fillScanColumnValid;
	private static int fillScanMinX;
	private static int fillScanMaxX;
	private static int fillScanMinZ;
	private static int fillScanMaxZ;
	private static int fillScanMinY;
	private static int fillScanMaxY;

	private CutsceneFreeze() {
	}

	/** Полный сброс состояния (старт/остановка кат-сцены). */
	static void reset() {
		shotFreezeShot = -1;
		waypointModeActive = false;
		palette.clear();
		lastPaletteIds = null;

		surfaceReady = false;
		surfaceRing = 0;
		surfaceRingDx = 0;
		surfaceRingDz = 0;
		surfaceRingDzMax = 0;
		surfaceRingDzInit = false;
		pendingSurfaceChunks.clear();
		pendingSurfaceChunkKeys.clear();
		pendingChunkActive = false;
		pendingChunkRef = null;
		surfaceLayers = 1;
		surfaceRequireAirNeighbor = true;
		surfaceLargeShot = false;
		tickCacheValid = false;
		tickCacheChunk = null;

		fillChunks.clear();
		fillChunkCursor = 0;
		fillPendingChunks.clear();
		fillPendingKeys.clear();
		fillQueue.clear();
		fillScanActive = false;
		fillScanChunk = null;
		fillScanColumnValid = false;
	}

	private static long budgetNanos(ModConfig.Cutscene settings) {
		double ms = settings.freezeBudgetMs;
		if (Double.isNaN(ms) || ms <= 0.0) {
			return DEFAULT_BUDGET_NANOS;
		}
		return (long) (Math.max(0.5, Math.min(10.0, ms)) * 1_000_000.0);
	}

	/** Кэшируемое разрешение списка блоков из cutscene.freezeBlocks (по умолчанию — лёд). */
	private static void ensurePalette(ModConfig.Cutscene settings) {
		if (!palette.isEmpty() && settings.freezeBlocks != null && settings.freezeBlocks.equals(lastPaletteIds)) {
			return;
		}
		palette.clear();
		lastPaletteIds = settings.freezeBlocks == null ? List.of() : new ArrayList<>(settings.freezeBlocks);
		if (settings.freezeBlocks != null) {
			for (String id : settings.freezeBlocks) {
				if (id == null || id.isBlank()) {
					continue;
				}
				Identifier parsed = Identifier.tryParse(id.trim());
				if (parsed != null) {
					BuiltInRegistries.BLOCK.getOptional(parsed).ifPresent(block -> {
						if (!palette.contains(block)) {
							palette.add(block);
						}
					});
				}
			}
		}
		if (palette.isEmpty()) {
			palette.add(Blocks.ICE);
		}
	}

	/** Выбирает центр заморозки: позиция игрока/участника (если включено) либо координаты кадра. */
	private static Vec3 resolveCenter(ServerLevel level, ModConfig.Cutscene settings,
			double fallbackX, double fallbackY, double fallbackZ) {
		if (settings.freezeCenterOnPlayer) {
			Vec3 viewer = CutsceneController.getPrimaryViewerPos(level);
			if (viewer != null) {
				return viewer;
			}
		}
		return new Vec3(fallbackX, fallbackY, fallbackZ);
	}

	/** Неблокирующий доступ к уже загруженному чанку с одноэлементным кэшем на тик. */
	private static LevelChunk getLoadedChunkCached(ServerChunkCache chunkSource, int chunkX, int chunkZ) {
		if (tickCacheValid && tickCacheChunkX == chunkX && tickCacheChunkZ == chunkZ) {
			return tickCacheChunk;
		}
		tickCacheChunkX = chunkX;
		tickCacheChunkZ = chunkZ;
		tickCacheValid = true;
		tickCacheChunk = chunkSource.getChunkNow(chunkX, chunkZ);
		return tickCacheChunk;
	}

	// ------------------------------------------------------------------
	// Старый режим waypoints — теперь тоже гладким кругом от игрока
	// ------------------------------------------------------------------

	/**
	 * Старый режим заморозки (waypoints): гладкий круг от центра, где находится
	 * игрок, постепенно расширяющийся до {@code cutscene.freezeRadius}.
	 */
	static void freezeWorld(MinecraftServer server, ModConfig.Cutscene settings,
			long durationTicks, long cutsceneTick) {
		ServerLevel level = EventController.eventLevel != null
				? EventController.eventLevel : server.overworld();
		if (level == null) {
			return;
		}
		ensurePalette(settings);
		if (!waypointModeActive) {
			waypointModeActive = true;
			Vec3 fallback = !EventController.lastFallenPos.equals(Vec3.ZERO)
					? EventController.lastFallenPos : EventController.origin;
			Vec3 center = resolveCenter(level, settings, fallback.x, fallback.y, fallback.z);
			prepareSurfaceRing(center.x, center.z, Math.max(8.0, settings.freezeRadius), settings);
		}
		double progress = durationTicks <= 0L
				? 1.0 : Math.min(1.0, (double) cutsceneTick / (double) durationTicks);
		int targetMaxRing = Math.max(1, (int) Math.ceil(surfaceMaxRing * (0.12 + 0.88 * progress)));
		int budget = Math.max(8, Math.min(SURFACE_MAX_COLUMNS_PER_TICK, settings.blocksPerTick));
		runSurfaceWave(level, settings, targetMaxRing, budget);
	}

	// ------------------------------------------------------------------
	// Режим кадров (shots)
	// ------------------------------------------------------------------

	/**
	 * Заморозка мира в режиме кадров: у каждого кадра своя зона.
	 * {@code surface} — круг расползается кольцами от игрока/центра;
	 * {@code fill} — воздушные блоки сферы заполняются изнутри наружу;
	 * {@code none} — без заморозки.
	 */
	static void tickShotFreeze(ServerLevel level, ModConfig.Cutscene settings,
			CutsceneController.ShotFrame frame) {
		if (frame == null || !settings.freezeWorld || level == null) {
			return;
		}
		ModConfig.Shot shot = frame.shot();
		String mode = shot.freezeMode == null ? "surface" : shot.freezeMode;
		if ("none".equals(mode)) {
			return;
		}
		ensurePalette(settings);
		if (shotFreezeShot != frame.index()) {
			shotFreezeShot = frame.index();
			waypointModeActive = false;
			resetSurfaceState();
			resetFillState();
			if ("fill".equals(mode)) {
				Vec3 center = resolveCenter(level, settings, shot.freezeX, shot.freezeY, shot.freezeZ);
				prepareFillFreeze(shot, center.x, center.y, center.z);
			} else {
				Vec3 center = resolveCenter(level, settings, shot.freezeX, shot.freezeY, shot.freezeZ);
				prepareSurfaceRing(center.x, center.z, Math.max(4.0, shot.freezeRadius), settings);
			}
		}
		if ("fill".equals(mode)) {
			tickFillFreeze(level, settings, shot);
		} else {
			int maxColumns = Math.min(SURFACE_MAX_COLUMNS_PER_TICK,
					Math.max(16, settings.freezeBlocksPerTick));
			runSurfaceWave(level, settings, surfaceMaxRing, maxColumns);
		}
	}

	// ------------------------------------------------------------------
	// Surface-заморозка: концентрические кольца от центра (O(1) RAM)
	// ------------------------------------------------------------------

	private static void resetSurfaceState() {
		surfaceReady = false;
		surfaceRing = 0;
		surfaceRingDx = 0;
		surfaceRingDz = 0;
		surfaceRingDzMax = 0;
		surfaceRingDzInit = false;
		surfaceLayers = 1;
		surfaceRequireAirNeighbor = true;
		surfaceLargeShot = false;
		pendingSurfaceChunks.clear();
		pendingSurfaceChunkKeys.clear();
		pendingChunkActive = false;
		pendingChunkRef = null;
	}

	private static void prepareSurfaceRing(double centerX, double centerZ, double radius,
			ModConfig.Cutscene settings) {
		resetSurfaceState();
		surfaceCenterExactX = centerX;
		surfaceCenterExactZ = centerZ;
		surfaceCenterX = (int) Math.floor(centerX);
		surfaceCenterZ = (int) Math.floor(centerZ);
		surfaceMaxRing = Math.max(1, (int) Math.ceil(radius));
		surfaceRadiusSq = radius * radius;
		surfaceLargeShot = radius > settings.freezeSingleLayerRadiusThreshold;
		surfaceLayers = surfaceLargeShot ? 1 : Math.max(1, Math.min(5, settings.freezeDepthLayers));
		surfaceRequireAirNeighbor = settings.freezeRequireAirNeighbor;
		surfaceRing = 0;
		surfaceRingDx = 0;
		surfaceRingDz = 0;
		surfaceRingDzMax = 0;
		surfaceRingDzInit = false;
		surfaceReady = true;
	}

	private static void runSurfaceWave(ServerLevel level, ModConfig.Cutscene settings,
			int maxRingAllowed, int maxColumns) {
		if (!surfaceReady) {
			return;
		}
		long budget = budgetNanos(settings);
		if (surfaceLargeShot) {
			// На огромных зонах (напр. radius 420) снижаем нагрузку на тик и поток пакетов клиенту,
			// чтобы камера не подвисала и не дёргалась рывками.
			maxColumns = Math.min(maxColumns, 1024);
			budget = Math.min(budget, 2_000_000L);
		}
		long deadline = System.nanoTime() + budget;
		ServerChunkCache chunkSource = level.getChunkSource();
		RandomSource random = level.random;
		boolean removeCover = settings.freezeRemoveFragileCover;
		boolean anyNonAir = settings.freezeAnyNonAir;
		int depthLayers = surfaceLayers;
		boolean requireAirNeighbor = surfaceRequireAirNeighbor;
		tickCacheValid = false;
		tickCacheChunk = null;

		int columnsDone = 0;
		int placedTotal = 0;
		int lastPlacedX = 0;
		int lastPlacedY = 0;
		int lastPlacedZ = 0;
		boolean hasPlaced = false;
		int loopCounter = 0;

		// 1. Основная волна: строго концентрическими кольцами r = 0, 1, 2, ...
		while (surfaceRing <= maxRingAllowed && columnsDone < maxColumns) {
			if ((loopCounter++ & DEADLINE_CHECK_MASK) == 0 && System.nanoTime() >= deadline) {
				break;
			}
			if (surfaceRing == 0) {
				int placed = tryFreezeColumn(level, chunkSource, surfaceCenterX, surfaceCenterZ,
						random, removeCover, anyNonAir, depthLayers, requireAirNeighbor);
				if (placed > 0) {
					placedTotal++;
					lastPlacedX = surfaceCenterX;
					lastPlacedY = placed - 1;
					lastPlacedZ = surfaceCenterZ;
					hasPlaced = true;
				}
				columnsDone++;
				surfaceRing = 1;
				surfaceRingDx = 0;
				surfaceRingDzInit = false;
				continue;
			}
			if (surfaceRingDx > surfaceRing) {
				surfaceRing++;
				surfaceRingDx = 0;
				surfaceRingDzInit = false;
				continue;
			}
			if (!surfaceRingDzInit) {
				int r = surfaceRing;
				int dx = surfaceRingDx;
				long rMaxSq = (long) r * r;
				long dxSq = (long) dx * dx;
				surfaceRingDzMax = (int) Math.floor(Math.sqrt(rMaxSq - dxSq));
				if (dx > r - 1) {
					surfaceRingDz = 0;
				} else {
					long rMinSq = (long) (r - 1) * (r - 1);
					surfaceRingDz = (int) Math.floor(Math.sqrt(rMinSq - dxSq)) + 1;
				}
				surfaceRingDzInit = true;
			}
			if (surfaceRingDz > surfaceRingDzMax) {
				surfaceRingDx++;
				surfaceRingDzInit = false;
				continue;
			}

			int dx = surfaceRingDx;
			int dz = surfaceRingDz++;

			// 4-сторонняя симметрия без повторов: каждый блок внутри диска посещается ровно 1 раз.
			int y1 = tryFreezeColumn(level, chunkSource, surfaceCenterX + dx, surfaceCenterZ + dz, random, removeCover, anyNonAir, depthLayers, requireAirNeighbor);
			if (y1 > 0) {
				placedTotal++;
				lastPlacedX = surfaceCenterX + dx;
				lastPlacedY = y1 - 1;
				lastPlacedZ = surfaceCenterZ + dz;
				hasPlaced = true;
			}
			columnsDone++;

			if (dx != 0) {
				int y2 = tryFreezeColumn(level, chunkSource, surfaceCenterX - dx, surfaceCenterZ + dz, random, removeCover, anyNonAir, depthLayers, requireAirNeighbor);
				if (y2 > 0) {
					placedTotal++;
					lastPlacedX = surfaceCenterX - dx;
					lastPlacedY = y2 - 1;
					lastPlacedZ = surfaceCenterZ + dz;
					hasPlaced = true;
				}
				columnsDone++;
			}
			if (dz != 0) {
				int y3 = tryFreezeColumn(level, chunkSource, surfaceCenterX + dx, surfaceCenterZ - dz, random, removeCover, anyNonAir, depthLayers, requireAirNeighbor);
				if (y3 > 0) {
					placedTotal++;
					lastPlacedX = surfaceCenterX + dx;
					lastPlacedY = y3 - 1;
					lastPlacedZ = surfaceCenterZ - dz;
					hasPlaced = true;
				}
				columnsDone++;
			}
			if (dx != 0 && dz != 0) {
				int y4 = tryFreezeColumn(level, chunkSource, surfaceCenterX - dx, surfaceCenterZ - dz, random, removeCover, anyNonAir, depthLayers, requireAirNeighbor);
				if (y4 > 0) {
					placedTotal++;
					lastPlacedX = surfaceCenterX - dx;
					lastPlacedY = y4 - 1;
					lastPlacedZ = surfaceCenterZ - dz;
					hasPlaced = true;
				}
				columnsDone++;
			}
		}

		// 2. Если остались отложенные незагруженные чанки и ещё есть время — добираем их.
		if ((pendingChunkActive || !pendingSurfaceChunks.isEmpty())
				&& columnsDone < maxColumns && System.nanoTime() < deadline) {
			int pendingPolls = 0;
			int pendingLimit = Math.min(64, pendingSurfaceChunks.size() + 1);
			while (columnsDone < maxColumns && System.nanoTime() < deadline) {
				if (!pendingChunkActive) {
					if (pendingSurfaceChunks.isEmpty() || pendingPolls++ >= pendingLimit) {
						break;
					}
					long key = pendingSurfaceChunks.pollFirst();
					int cx = ChunkPos.getX(key);
					int cz = ChunkPos.getZ(key);
					LevelChunk chunk = chunkSource.getChunkNow(cx, cz);
					if (chunk == null) {
						pendingSurfaceChunks.addLast(key);
						continue;
					}
					pendingSurfaceChunkKeys.remove(key);
					pendingChunkActive = true;
					pendingChunkX = cx;
					pendingChunkZ = cz;
					pendingChunkCol = 0;
					pendingChunkRef = chunk;
				}
				int localX = pendingChunkCol >> 4;
				int localZ = pendingChunkCol & 15;
				pendingChunkCol++;
				int x = (pendingChunkX << 4) + localX;
				int z = (pendingChunkZ << 4) + localZ;
				double ddx = x + 0.5 - surfaceCenterExactX;
				double ddz = z + 0.5 - surfaceCenterExactZ;
				if (ddx * ddx + ddz * ddz <= surfaceRadiusSq) {
					int placed = freezeColumnInChunk(level, chunkSource, pendingChunkRef, x, z,
							random, removeCover, anyNonAir, depthLayers, requireAirNeighbor);
					if (placed > 0) {
						placedTotal++;
						lastPlacedX = x;
						lastPlacedY = placed - 1;
						lastPlacedZ = z;
						hasPlaced = true;
					}
				}
				columnsDone++;
				if (pendingChunkCol >= 256) {
					pendingChunkActive = false;
					pendingChunkRef = null;
				}
			}
		}

		if (hasPlaced && placedTotal > 0 && settings.freezeParticleCount > 0) {
			int count = Math.min(settings.freezeParticleCount, Math.max(4, placedTotal / 16));
			level.sendParticles(Fx.particle(settings.freezeParticle, ParticleTypes.SNOWFLAKE),
					lastPlacedX + 0.5, lastPlacedY + 1.0, lastPlacedZ + 0.5,
					count, 3.0, 0.8, 3.0, 0.03);
		}
	}

	/**
	 * Проверяет попадание колонки в круг и загруженность чанка.
	 * @return {@code y + 1} (строго &gt; 0), если блок реально заменён; {@code 0} — если пропущен.
	 */
	private static int tryFreezeColumn(ServerLevel level, ServerChunkCache chunkSource,
			int x, int z, RandomSource random, boolean removeCover, boolean anyNonAir,
			int depthLayers, boolean requireAirNeighbor) {
		double dx = x + 0.5 - surfaceCenterExactX;
		double dz = z + 0.5 - surfaceCenterExactZ;
		if (dx * dx + dz * dz > surfaceRadiusSq) {
			return 0;
		}
		int chunkX = x >> 4;
		int chunkZ = z >> 4;
		LevelChunk chunk = getLoadedChunkCached(chunkSource, chunkX, chunkZ);
		if (chunk == null) {
			if (pendingSurfaceChunkKeys.size() < MAX_PENDING_CHUNKS) {
				long key = ChunkPos.asLong(chunkX, chunkZ);
				if (pendingSurfaceChunkKeys.add(key)) {
					pendingSurfaceChunks.addLast(key);
				}
			}
			return 0;
		}
		return freezeColumnInChunk(level, chunkSource, chunk, x, z, random, removeCover, anyNonAir,
				depthLayers, requireAirNeighbor);
	}

	/**
	 * Безопасно заменяет верхний блок колонки (и при {@code depthLayers > 1} — ещё несколько слоёв вглубь,
	 * при {@code requireAirNeighbor=true} только блоки, граничащие с воздухом хотя бы с одной из 6 сторон).
	 * При {@code anyNonAir=true} используется {@link Heightmap.Types#WORLD_SURFACE} —
	 * замораживается любой верхний не-воздушный блок (листва, вода, цветы, трава, стекло и др.),
	 * кроме бедрока и блоков с {@code BlockEntity} (сундуки, бочки, таблички).
	 */
	private static int freezeColumnInChunk(ServerLevel level, ServerChunkCache chunkSource, LevelChunk chunk,
			int x, int z, RandomSource random, boolean removeCover, boolean anyNonAir,
			int depthLayers, boolean requireAirNeighbor) {
		Heightmap.Types mapType = anyNonAir
				? Heightmap.Types.WORLD_SURFACE
				: Heightmap.Types.MOTION_BLOCKING_NO_LEAVES;
		// ChunkAccess#getHeight в Mojang mappings уже возвращает Y самого верхнего блока
		// (getFirstAvailable - 1), в отличие от Level#getHeight, который возвращает Y+1.
		int topY = chunk.getHeight(mapType, x & 15, z & 15);
		int minY = level.getMinY();
		int maxY = level.getMaxY();
		if (topY < minY || topY >= maxY) {
			return 0;
		}
		MUT_POS.set(x, topY, z);
		BlockState state = chunk.getBlockState(MUT_POS);
		if (state.isAir() && topY - 1 >= minY) {
			topY--;
			MUT_POS.set(x, topY, z);
			state = chunk.getBlockState(MUT_POS);
		}
		if (state.isAir()) {
			return 0;
		}
		int replacedY = 0;
		if (anyNonAir) {
			if (!state.is(Blocks.BEDROCK)
					&& !state.hasBlockEntity()
					&& chunk.getBlockEntity(MUT_POS) == null
					&& !palette.contains(state.getBlock())) {
				Block frozen = palette.get(random.nextInt(palette.size()));
				level.setBlock(MUT_POS, frozen.defaultBlockState(), FREEZE_SET_BLOCK_FLAGS);
				replacedY = topY + 1;
			}
		} else {
			if (state.is(Blocks.BEDROCK)
					|| state.hasBlockEntity()
					|| chunk.getBlockEntity(MUT_POS) != null) {
				return 0;
			}
			if (isFragileCover(state)) {
				if (!removeCover || topY - 1 < minY) {
					return 0;
				}
				level.setBlock(MUT_POS, AIR_STATE, FREEZE_SET_BLOCK_FLAGS);
				topY--;
				MUT_POS.set(x, topY, z);
				state = chunk.getBlockState(MUT_POS);
				if (state.isAir() || state.is(Blocks.BEDROCK)
						|| state.hasBlockEntity() || chunk.getBlockEntity(MUT_POS) != null) {
					return 0;
				}
			}
			if (removeCover && topY + 1 < maxY) {
				MUT_ABOVE.set(x, topY + 1, z);
				BlockState above = chunk.getBlockState(MUT_ABOVE);
				if (chunk.getBlockEntity(MUT_ABOVE) == null && isFragileCover(above)) {
					level.setBlock(MUT_ABOVE, AIR_STATE, FREEZE_SET_BLOCK_FLAGS);
					if (topY + 2 < maxY) {
						MUT_ABOVE2.set(x, topY + 2, z);
						BlockState above2 = chunk.getBlockState(MUT_ABOVE2);
						if (chunk.getBlockEntity(MUT_ABOVE2) == null && isFragileCover(above2)) {
							level.setBlock(MUT_ABOVE2, AIR_STATE, FREEZE_SET_BLOCK_FLAGS);
						}
					}
				}
			}
			Block frozen = palette.get(random.nextInt(palette.size()));
			if (!state.is(frozen)) {
				level.setBlock(MUT_POS, frozen.defaultBlockState(), FREEZE_SET_BLOCK_FLAGS);
				replacedY = topY + 1;
			}
		}

		// Нижние слои (2..depthLayers): при requireAirNeighbor=true морозим только те блоки,
		// которые имеют воздух хотя бы с одной из 6 сторон (склоны, обрывы, деревья, навесы).
		for (int layer = 1; layer < depthLayers; layer++) {
			int y = topY - layer;
			if (y < minY) {
				break;
			}
			MUT_POS.set(x, y, z);
			BlockState below = chunk.getBlockState(MUT_POS);
			if (below.isAir() || below.is(Blocks.BEDROCK)
					|| below.hasBlockEntity() || chunk.getBlockEntity(MUT_POS) != null
					|| palette.contains(below.getBlock())) {
				continue;
			}
			if (requireAirNeighbor && !hasAirNeighbor(chunkSource, chunk, x, y, z, minY, maxY)) {
				continue;
			}
			Block frozen = palette.get(random.nextInt(palette.size()));
			level.setBlock(MUT_POS, frozen.defaultBlockState(), FREEZE_SET_BLOCK_FLAGS);
			if (replacedY == 0) {
				replacedY = y + 1;
			}
		}
		return replacedY;
	}

	/**
	 * Неблокирующе проверяет 6 соседей точки (x, y, z) на наличие воздуха.
	 * При пересечении границы чанка использует {@link ServerChunkCache#getChunkNow(int, int)},
	 * не затрагивая одноэлементный кэш {@code tickCacheChunk}.
	 */
	private static boolean hasAirNeighbor(ServerChunkCache chunkSource, LevelChunk currentChunk,
			int x, int y, int z, int minY, int maxY) {
		if (y + 1 >= maxY || isNeighborAir(chunkSource, currentChunk, x, y + 1, z)) {
			return true;
		}
		if (y - 1 >= minY && isNeighborAir(chunkSource, currentChunk, x, y - 1, z)) {
			return true;
		}
		return isNeighborAir(chunkSource, currentChunk, x + 1, y, z)
				|| isNeighborAir(chunkSource, currentChunk, x - 1, y, z)
				|| isNeighborAir(chunkSource, currentChunk, x, y, z + 1)
				|| isNeighborAir(chunkSource, currentChunk, x, y, z - 1);
	}

	private static boolean isNeighborAir(ServerChunkCache chunkSource, LevelChunk currentChunk,
			int nx, int ny, int nz) {
		ChunkPos currentPos = currentChunk.getPos();
		int cx = nx >> 4;
		int cz = nz >> 4;
		LevelChunk targetChunk = (cx == currentPos.x && cz == currentPos.z)
				? currentChunk
				: chunkSource.getChunkNow(cx, cz);
		if (targetChunk == null) {
			return false;
		}
		MUT_NEIGHBOR.set(nx, ny, nz);
		return targetChunk.getBlockState(MUT_NEIGHBOR).isAir();
	}

	/**
	 * Хрупкий наземный покров, который при обновлении опоры выпадает предметами:
	 * опавшая листва на земле (leaf_litter), трава, папоротники, цветы, слои снега,
	 * саженцы, посевы. Блоки с {@code BlockEntity} (сундуки, таблички, баннеры) не трогаем.
	 */
	private static boolean isFragileCover(BlockState state) {
		if (state.isAir() || state.is(Blocks.BEDROCK) || state.hasBlockEntity()) {
			return false;
		}
		if (!state.getFluidState().isEmpty()) {
			return false;
		}
		return state.canBeReplaced()
				|| state.is(BlockTags.FLOWERS)
				|| state.is(BlockTags.SMALL_FLOWERS)
				|| state.is(BlockTags.SAPLINGS)
				|| state.is(BlockTags.CROPS)
				|| state.is(BlockTags.REPLACEABLE_BY_TREES);
	}

	// ------------------------------------------------------------------
	// Fill-заморозка (для подземных баз)
	// ------------------------------------------------------------------

	private static void resetFillState() {
		fillChunks.clear();
		fillChunkCursor = 0;
		fillPendingChunks.clear();
		fillPendingKeys.clear();
		fillQueue.clear();
		fillScanActive = false;
		fillScanChunk = null;
		fillScanColumnValid = false;
	}

	/** Собирает чанки сферы в порядке от центра к краю. */
	private static void prepareFillFreeze(ModConfig.Shot shot,
			double centerX, double centerY, double centerZ) {
		resetFillState();
		fillCenterX = centerX;
		fillCenterY = centerY;
		fillCenterZ = centerZ;
		double radius = Math.max(2.0, shot.freezeRadius);
		double radiusSq = radius * radius;
		int minChunkX = ((int) Math.floor(centerX - radius)) >> 4;
		int maxChunkX = ((int) Math.floor(centerX + radius)) >> 4;
		int minChunkZ = ((int) Math.floor(centerZ - radius)) >> 4;
		int maxChunkZ = ((int) Math.floor(centerZ + radius)) >> 4;
		for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
			double nearestX = Math.max(chunkX * 16.0, Math.min(centerX, chunkX * 16.0 + 16.0));
			double dx = nearestX - centerX;
			for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
				double nearestZ = Math.max(chunkZ * 16.0, Math.min(centerZ, chunkZ * 16.0 + 16.0));
				double dz = nearestZ - centerZ;
				if (dx * dx + dz * dz > radiusSq) {
					continue;
				}
				double distX = chunkX * 16.0 + 8.0 - centerX;
				double distZ = chunkZ * 16.0 + 8.0 - centerZ;
				fillChunks.add(new FreezeChunk(chunkX, chunkZ, distX * distX + distZ * distZ));
			}
		}
		fillChunks.sort(Comparator.comparingDouble(FreezeChunk::distanceSq));
	}

	/** Начинает сканирование очередного загруженного чанка сферы (неблокирующе). */
	private static boolean beginNextFillChunk(ServerLevel level, ServerChunkCache chunkSource, ModConfig.Shot shot) {
		int pendingLimit = Math.min(64, fillPendingChunks.size());
		for (int i = 0; i < pendingLimit; i++) {
			FreezeChunk pending = fillPendingChunks.pollFirst();
			if (pending == null) {
				break;
			}
			LevelChunk chunk = chunkSource.getChunkNow(pending.chunkX(), pending.chunkZ());
			if (chunk == null) {
				fillPendingChunks.addLast(pending);
				continue;
			}
			fillPendingKeys.remove(ChunkPos.asLong(pending.chunkX(), pending.chunkZ()));
			initFillChunk(level, chunk, shot, pending.chunkX(), pending.chunkZ());
			return true;
		}
		int attempts = 0;
		while (fillChunkCursor < fillChunks.size() && attempts++ < 512) {
			FreezeChunk next = fillChunks.get(fillChunkCursor++);
			LevelChunk chunk = chunkSource.getChunkNow(next.chunkX(), next.chunkZ());
			if (chunk == null) {
				long key = ChunkPos.asLong(next.chunkX(), next.chunkZ());
				if (fillPendingKeys.size() < MAX_PENDING_CHUNKS && fillPendingKeys.add(key)) {
					fillPendingChunks.addLast(next);
				}
				continue;
			}
			initFillChunk(level, chunk, shot, next.chunkX(), next.chunkZ());
			return true;
		}
		return false;
	}

	private static void initFillChunk(ServerLevel level, LevelChunk chunk, ModConfig.Shot shot,
			int chunkX, int chunkZ) {
		fillScanActive = true;
		fillScanChunk = chunk;
		fillScanColumnValid = false;
		double radius = Math.max(2.0, shot.freezeRadius);
		fillScanMinX = Math.max(chunkX * 16, (int) Math.floor(fillCenterX - radius));
		fillScanMaxX = Math.min(chunkX * 16 + 15, (int) Math.ceil(fillCenterX + radius));
		fillScanMinZ = Math.max(chunkZ * 16, (int) Math.floor(fillCenterZ - radius));
		fillScanMaxZ = Math.min(chunkZ * 16 + 15, (int) Math.ceil(fillCenterZ + radius));
		fillScanMinY = Math.max(level.getMinY(), (int) Math.floor(fillCenterY - radius));
		fillScanMaxY = Math.min(level.getMaxY() - 1, (int) Math.ceil(fillCenterY + radius));
		fillScanX = fillScanMinX;
		fillScanZ = fillScanMinZ;
		fillScanY = fillScanMinY;
		fillScanYTo = fillScanMinY - 1;
	}

	/**
	 * Ставит блоки fill-заморозки из очереди и постепенно досканирует чанки сферы.
	 * Использует {@link ArrayDeque} (без копирования списков) и неблокирующий доступ к чанкам.
	 */
	private static void tickFillFreeze(ServerLevel level, ModConfig.Cutscene settings, ModConfig.Shot shot) {
		long deadline = System.nanoTime() + budgetNanos(settings);
		ServerChunkCache chunkSource = level.getChunkSource();
		tickCacheValid = false;
		tickCacheChunk = null;

		double radius = Math.max(2.0, shot.freezeRadius);
		double r2 = radius * radius;
		double clearanceSq = CAMERA_FREEZE_CLEARANCE * CAMERA_FREEZE_CLEARANCE;
		double segAx = shot.x;
		double segAy = shot.y;
		double segAz = shot.z;
		double segBx = shot.x + shot.dx;
		double segBy = shot.y + shot.dy;
		double segBz = shot.z + shot.dz;

		// 1. Досканируем сферу, пока в очереди есть место и не вышел бюджет.
		while (System.nanoTime() < deadline && fillQueue.size() < FILL_FREEZE_MAX_QUEUE) {
			if (!fillScanActive && !beginNextFillChunk(level, chunkSource, shot)) {
				break;
			}
			if (!fillScanColumnValid) {
				double dx = fillScanX + 0.5 - fillCenterX;
				double dz = fillScanZ + 0.5 - fillCenterZ;
				double horizontalSq = dx * dx + dz * dz;
				if (horizontalSq > r2) {
					fillScanYTo = fillScanY - 1;
				} else {
					double halfHeight = Math.sqrt(r2 - horizontalSq);
					fillScanY = Math.max(fillScanMinY, (int) Math.ceil(fillCenterY - halfHeight - 0.5));
					fillScanYTo = Math.min(fillScanMaxY, (int) Math.floor(fillCenterY + halfHeight - 0.5));
				}
				fillScanColumnValid = true;
				if (System.nanoTime() >= deadline) {
					break;
				}
			}
			boolean queueFull = false;
			while (fillScanY <= fillScanYTo) {
				int y = fillScanY++;
				double dx = fillScanX + 0.5 - fillCenterX;
				double dy = y + 0.5 - fillCenterY;
				double dz = fillScanZ + 0.5 - fillCenterZ;
				if (dx * dx + dy * dy + dz * dz > r2) {
					continue;
				}
				MUT_POS.set(fillScanX, y, fillScanZ);
				if (!fillScanChunk.getBlockState(MUT_POS).isAir()) {
					continue;
				}
				if (distanceSqPointToSegment(fillScanX + 0.5, y + 0.5, fillScanZ + 0.5,
						segAx, segAy, segAz, segBx, segBy, segBz) < clearanceSq) {
					continue;
				}
				fillQueue.addLast(MUT_POS.immutable());
				if (fillQueue.size() >= FILL_FREEZE_MAX_QUEUE) {
					queueFull = true;
					break;
				}
			}
			if (queueFull || fillScanY <= fillScanYTo) {
				break;
			}
			fillScanColumnValid = false;
			fillScanY = fillScanMinY;
			fillScanZ++;
			if (fillScanZ > fillScanMaxZ) {
				fillScanZ = fillScanMinZ;
				fillScanX++;
			}
			if (fillScanX > fillScanMaxX) {
				fillScanActive = false;
				fillScanChunk = null;
				fillScanColumnValid = false;
			}
		}

		// 2. Ставим блоки из очереди с флагами без дропа и без обновления соседей.
		if (fillQueue.isEmpty()) {
			return;
		}
		int cap = Math.max(8, Math.min(FILL_FREEZE_MAX_BATCH, settings.freezeBlocksPerTick));
		RandomSource random = level.random;
		BlockPos last = null;
		int placed = 0;
		for (int i = 0; i < cap && !fillQueue.isEmpty(); i++) {
			if ((i & DEADLINE_CHECK_MASK) == DEADLINE_CHECK_MASK && System.nanoTime() >= deadline) {
				break;
			}
			BlockPos pos = fillQueue.pollFirst();
			LevelChunk chunk = getLoadedChunkCached(chunkSource, pos.getX() >> 4, pos.getZ() >> 4);
			if (chunk == null || !chunk.getBlockState(pos).isAir()) {
				continue;
			}
			Block frozen = palette.get(random.nextInt(palette.size()));
			level.setBlock(pos, frozen.defaultBlockState(), FREEZE_SET_BLOCK_FLAGS);
			last = pos;
			placed++;
		}
		if (last != null && placed > 0 && settings.freezeParticleCount > 0) {
			int count = Math.min(settings.freezeParticleCount, Math.max(6, placed / 12));
			level.sendParticles(Fx.particle(settings.freezeParticle, ParticleTypes.SNOWFLAKE),
					last.getX() + 0.5, last.getY() + 0.8, last.getZ() + 0.5,
					count, 2.0, 1.2, 2.0, 0.03);
		}
	}

	private static double distanceSqPointToSegment(double px, double py, double pz,
			double ax, double ay, double az, double bx, double by, double bz) {
		double abx = bx - ax;
		double aby = by - ay;
		double abz = bz - az;
		double abLenSq = abx * abx + aby * aby + abz * abz;
		double t = abLenSq <= 1.0E-9 ? 0.0
				: ((px - ax) * abx + (py - ay) * aby + (pz - az) * abz) / abLenSq;
		t = Math.max(0.0, Math.min(1.0, t));
		double qx = ax + abx * t - px;
		double qy = ay + aby * t - py;
		double qz = az + abz * t - pz;
		return qx * qx + qy * qy + qz * qz;
	}
}
