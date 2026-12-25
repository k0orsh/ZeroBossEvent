package dev.zeroboss.zeroevent.event;

import com.google.common.collect.ImmutableMultimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import com.mojang.math.Transformation;
import dev.zeroboss.zeroevent.config.ModConfig;
import dev.zeroboss.zeroevent.util.Fx;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Brightness;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/**
 * Сферы огня/света в фазе мерзлоты.
 *
 * <p>Визуал сферы — {@link Display.ItemDisplay} с головой игрока ({@code player_head})
 * и {@link ItemDisplayContext#FIXED}, благодаря чему геометрический центр модели
 * строго совпадает с координатой сущности и центром хитбокса {@link Interaction}.</p>
 */
final class LightOrbManager {
	static final String ORB_TAG = "zbe_light_orb";
	/** Подпись профиля из текстуры (для полноты GameProfile). */
	private static final String ORB_PROFILE_NAME = "Eun0mia";
	/** Базовый масштаб головы в режиме FIXED, чтобы при displayScale=1.0 она заполняла хитбокс ~1.8–2.0 блока. */
	private static final float HEAD_BASE_SCALE = 3.6f;

	private static final class Orb {
		final ServerLevel level;
		final Vec3 ground;
		final Vec3 center;
		final Display.ItemDisplay visual;
		final Interaction interaction;
		int hitsTaken;
		long lastHitTick = Long.MIN_VALUE;
		/** Сколько тиков осталось до самостоятельного исчезновения сферы. */
		int ticksLeft;

		Orb(ServerLevel level, Vec3 ground, Vec3 center,
			Display.ItemDisplay visual, Interaction interaction, int lifetimeTicks) {
			this.level = level;
			this.ground = ground;
			this.center = center;
			this.visual = visual;
			this.interaction = interaction;
			this.ticksLeft = Math.max(1, lifetimeTicks);
		}
	}

	private static final class WarmZone {
		final ServerLevel level;
		final Vec3 center;
		final double radius;
		int ticksLeft;
		int pulseTicksLeft;

		WarmZone(ServerLevel level, Vec3 center, double radius, int durationTicks) {
			this.level = level;
			this.center = center;
			this.radius = radius;
			this.ticksLeft = durationTicks;
			this.pulseTicksLeft = 0;
		}
	}

	private static final List<Orb> ORBS = new ArrayList<>();
	private static final List<WarmZone> ZONES = new ArrayList<>();
	private static int spawnTimer;

	private LightOrbManager() {
	}

	/** Сущность (визуал или хитбокс) принадлежит сфере огня/света. */
	static boolean isOrbEntity(Entity entity) {
		return entity != null && entity.getTags().contains(ORB_TAG);
	}

	/** Игрок ударил по хитбоксу сферы; true — удар засчитан. */
	static boolean hit(Player player, Entity entity) {
		if (!(player instanceof ServerPlayer serverPlayer) || !(entity instanceof Interaction interaction)) {
			return false;
		}
		if (EventController.phase != EventController.Phase.FROST) {
			return false;
		}
		UUID id = serverPlayer.getUUID();
		if (!EventController.PARTICIPANTS.contains(id) || EventController.DEAD.contains(id)) {
			return false;
		}
		ModConfig config = ModConfig.get();
		ModConfig.LightOrbs settings = config.lightOrbs;
		if (!settings.enabled) {
			return false;
		}
		Orb orb = findOrb(interaction);
		if (orb == null || orb.interaction.isRemoved() || orb.visual.isRemoved()) {
			return false;
		}
		long now = orb.level.getGameTime();
		if (orb.lastHitTick == now) {
			return true;
		}
		orb.lastHitTick = now;
		orb.hitsTaken++;
		ParticleOptions particle = Fx.particle(settings.warmParticle, ParticleTypes.FLAME);
		Fx.particles(orb.level, orb.center, particle, 10, 0.6, 0.06);
		Fx.sound(orb.level, orb.center, SoundEvents.BLAZE_HURT, SoundSource.PLAYERS, 0.7f, 1.35f);
		// Сравниваем с текущим значением из конфига, а не с зафиксированным при спавне:
		// /zeroevent reload сразу меняет нужное число ударов и для уже существующих сфер.
		if (orb.hitsTaken >= Math.max(1, settings.hitsRequired)) {
			breakOrb(orb, settings);
		}
		return true;
	}

	private static Orb findOrb(Interaction interaction) {
		for (Orb orb : ORBS) {
			if (orb.interaction == interaction) {
				return orb;
			}
		}
		return null;
	}

	/** Основной тик механики: спавн сфер, анимация, тёплые зоны и их импульсы. */
	static void tick(MinecraftServer server, ModConfig config, long delta) {
		ModConfig.LightOrbs settings = config.lightOrbs;
		cleanupInvalidOrbs();
		tickOrbs(server, settings, delta);
		tickZones(server, config, delta);
		if (!settings.enabled) {
			return;
		}
		spawnTimer += (int) Math.max(1L, delta);
		if (spawnTimer < settings.spawnIntervalTicks) {
			return;
		}
		spawnTimer = 0;
		if (ORBS.size() >= settings.maxOrbs) {
			return;
		}
		trySpawnOrb(server, settings);
	}

	private static void cleanupInvalidOrbs() {
		Iterator<Orb> iterator = ORBS.iterator();
		while (iterator.hasNext()) {
			Orb orb = iterator.next();
			if (orb.visual.isRemoved() || orb.interaction.isRemoved()) {
				discardOrbEntities(orb);
				iterator.remove();
			}
		}
	}

	/** Удаляет все сущности сферы: визуал и хитбокс. */
	private static void discardOrbEntities(Orb orb) {
		if (!orb.visual.isRemoved()) {
			orb.visual.discard();
		}
		if (!orb.interaction.isRemoved()) {
			orb.interaction.discard();
		}
	}

	private static void tickOrbs(MinecraftServer server, ModConfig.LightOrbs settings, long delta) {
		if (ORBS.isEmpty()) {
			return;
		}
		ParticleOptions particle = Fx.particle(settings.warmParticle, ParticleTypes.FLAME);
		boolean pulse = server.getTickCount() % 8L == 0L;
		int step = (int) Math.max(1L, delta);
		Iterator<Orb> iterator = ORBS.iterator();
		while (iterator.hasNext()) {
			Orb orb = iterator.next();
			// Неразбитая сфера сама исчезает по истечении lifetimeTicks (по умолчанию 5 минут).
			orb.ticksLeft -= step;
			if (orb.ticksLeft <= 0) {
				iterator.remove();
				discardOrbEntities(orb);
				Fx.particles(orb.level, orb.center, particle, 12, 0.5, 0.04);
				continue;
			}
			if (orb.level.getGameTime() % 20L == 0L) {
				Fx.particles(orb.level, orb.center, particle, 2, 0.45, 0.01);
			}
			if (pulse) {
				Fx.ring(orb.level, orb.ground.add(0.0, 0.15, 0.0), 0.9, 10, particle, 0.01);
			}
		}
	}

	private static void tickZones(MinecraftServer server, ModConfig config, long delta) {
		if (ZONES.isEmpty()) {
			return;
		}
		ModConfig.LightOrbs settings = config.lightOrbs;
		ParticleOptions particle = Fx.particle(settings.warmParticle, ParticleTypes.FLAME);
		Iterator<WarmZone> iterator = ZONES.iterator();
		while (iterator.hasNext()) {
			WarmZone zone = iterator.next();
			zone.ticksLeft -= (int) Math.max(1L, delta);
			if (zone.ticksLeft <= 0) {
				iterator.remove();
				continue;
			}
			zone.pulseTicksLeft -= (int) Math.max(1L, delta);
			if (zone.pulseTicksLeft <= 0) {
				zone.pulseTicksLeft = Math.max(1, settings.warmIntervalTicks);
				applyWarmPulse(server, config, zone, particle);
			}
			if (server.getTickCount() % 10L == 0L) {
				Fx.ring(zone.level, new Vec3(zone.center.x, zone.center.y + 0.15, zone.center.z),
						zone.radius, 28, particle, 0.0);
				Fx.particles(zone.level, zone.center.add(0.0, 1.0, 0.0),
						particle, settings.warmParticleCount, zone.radius * 0.35, 0.03);
			}
		}
	}

	private static void applyWarmPulse(MinecraftServer server, ModConfig config, WarmZone zone,
									   ParticleOptions particle) {
		ModConfig.Frost frost = config.frost;
		ModConfig.LightOrbs settings = config.lightOrbs;
		double radiusSq = zone.radius * zone.radius;
		double reduction = frost.max * Math.max(0.0, settings.frostReductionPercent) / 100.0;
		for (UUID id : EventController.PARTICIPANTS) {
			if (EventController.DEAD.contains(id) || EventController.DOOMED.containsKey(id)) {
				continue;
			}
			ServerPlayer player = server.getPlayerList().getPlayer(id);
			if (player == null || player.level() != zone.level || !player.isAlive()) {
				continue;
			}
			if (player.position().distanceToSqr(zone.center) > radiusSq) {
				continue;
			}
			double value = EventController.FROST.getOrDefault(id, frost.start);
			EventController.FROST.put(id, Math.max(frost.min, value - reduction));
		}
		Fx.ring(zone.level, new Vec3(zone.center.x, zone.center.y + 0.15, zone.center.z),
				zone.radius, 36, particle, 0.02);
		Fx.particles(zone.level, zone.center.add(0.0, 1.0, 0.0),
				particle, settings.warmParticleCount, zone.radius * 0.35, 0.04);
	}

	private static void trySpawnOrb(MinecraftServer server, ModConfig.LightOrbs settings) {
		ServerLevel level = EventController.eventLevel != null
				? EventController.eventLevel : server.overworld();
		if (level == null) {
			return;
		}
		List<ServerPlayer> anchors = new ArrayList<>();
		for (UUID id : EventController.PARTICIPANTS) {
			if (EventController.DEAD.contains(id) || EventController.DOOMED.containsKey(id)) {
				continue;
			}
			ServerPlayer player = server.getPlayerList().getPlayer(id);
			if (player != null && player.level() == level && player.isAlive() && !player.isSpectator()) {
				anchors.add(player);
			}
		}
		if (anchors.isEmpty()) {
			return;
		}
		RandomSource random = level.random;
		Vec3 centerAnchor = anchors.get(random.nextInt(anchors.size())).position();
		double maxDist = Math.max(settings.minSpawnDistance + 1.0, settings.spawnRadius);
		double minDist = Math.min(settings.minSpawnDistance, maxDist);
		WorldBorder border = level.getWorldBorder();
		double borderMargin = Math.max(settings.hitboxWidth, 2.0) * 0.5 + 0.25;
		for (int attempt = 0; attempt < 64; attempt++) {
			double angle = random.nextDouble() * Math.PI * 2.0;
			double distance = minDist + random.nextDouble() * (maxDist - minDist);
			int x = (int) Math.floor(centerAnchor.x + Math.cos(angle) * distance);
			int z = (int) Math.floor(centerAnchor.z + Math.sin(angle) * distance);
			double spawnX = x + 0.5;
			double spawnZ = z + 0.5;
			// Точка спавна и весь хитбокс сферы должны быть внутри барьера мира.
			if (!border.isWithinBounds(spawnX - borderMargin, spawnZ - borderMargin)
					|| !border.isWithinBounds(spawnX + borderMargin, spawnZ + borderMargin)) {
				continue;
			}
			BlockPos probe = new BlockPos(x, level.getSeaLevel(), z);
			if (!level.isLoaded(probe)) {
				continue;
			}
			int topY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
			if (topY < level.getMinY() || topY + 4 > level.getMaxY()) {
				continue;
			}
			BlockPos groundPos = new BlockPos(x, topY, z);
			BlockState groundState = level.getBlockState(groundPos);
			if (groundState.isAir() || !groundState.getFluidState().isEmpty()
					|| !groundState.isFaceSturdy(level, groundPos, Direction.UP)
					|| isUnsafeGround(groundState)) {
				continue;
			}
			BlockPos base = groundPos.above();
			// Сфера парит в воздухе на 1–2 блока выше безопасной точки, поэтому
			// проверяем свободное место и над ней.
			if (!level.getBlockState(base).isAir() || !level.getBlockState(base.above()).isAir()
					|| !level.getBlockState(base.above(2)).isAir()) {
				continue;
			}
			Vec3 ground = new Vec3(spawnX, base.getY(), spawnZ);
			if (isSpawnBlocked(level, ground)) {
				continue;
			}
			// Высота над безопасной поверхностью: 1 или 2 блока (в воздухе).
			int hover = 1 + random.nextInt(2);
			spawnOrb(level, ground, settings, hover);
			return;
		}
	}

	/** Опасные/колючие блоки, на которые сферу ставить нельзя. */
	private static boolean isUnsafeGround(BlockState state) {
		return state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CACTUS)
				|| state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE)
				|| state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE)
				|| state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.WITHER_ROSE)
				|| state.is(Blocks.POWDER_SNOW);
	}

	private static boolean isSpawnBlocked(ServerLevel level, Vec3 ground) {
		for (Orb orb : ORBS) {
			if (orb.level == level && orb.ground.distanceToSqr(ground) < 25.0) {
				return true;
			}
		}
		for (WarmZone zone : ZONES) {
			if (zone.level == level && zone.center.distanceToSqr(ground) < zone.radius * zone.radius) {
				return true;
			}
		}
		return false;
	}

	private static void spawnOrb(ServerLevel level, Vec3 ground, ModConfig.LightOrbs settings, int hover) {
		// Единый геометрический центр сферы и хитбокса
		Vec3 center = ground.add(0.0, hover + settings.hitboxHeight * 0.5, 0.0);

		// 1. Хитбокс Interaction (его координата pos — нижняя грань по центру)
		Interaction interaction = new Interaction(EntityType.INTERACTION, level);
		interaction.setWidth((float) settings.hitboxWidth);
		interaction.setHeight((float) settings.hitboxHeight);
		interaction.setResponse(true);
		interaction.setNoGravity(true);
		interaction.setInvulnerable(true);
		interaction.setSilent(true);
		interaction.noPhysics = true;
		interaction.setPos(center.x, center.y - settings.hitboxHeight * 0.5, center.z);
		interaction.addTag(ORB_TAG);
		if (!level.addFreshEntity(interaction)) {
			return;
		}

		// 2. Визуал ItemDisplay ставится ровно в ту же точку center без смещений и riding-посредников
		Display.ItemDisplay visual = new Display.ItemDisplay(EntityType.ITEM_DISPLAY, level);
		visual.setItemStack(orbHead(settings));
		// FIXED центрирует модель головы строго в (0, 0, 0) сущности
		visual.setItemTransform(ItemDisplayContext.FIXED);
		visual.setNoGravity(true);
		visual.setInvulnerable(true);
		visual.setSilent(true);
		visual.noPhysics = true;
		visual.setBrightnessOverride(Brightness.FULL_BRIGHT);
		visual.setTransformation(orbVisualTransformation(settings));
		visual.setPos(center.x, center.y, center.z);
		visual.addTag(ORB_TAG);
		if (!level.addFreshEntity(visual)) {
			interaction.discard();
			return;
		}

		Orb orb = new Orb(level, ground, center, visual, interaction, settings.lifetimeTicks);
		ORBS.add(orb);

		ParticleOptions particle = Fx.particle(settings.warmParticle, ParticleTypes.FLAME);
		Fx.ring(level, ground.add(0.0, 0.15, 0.0), 1.4, 20, particle, 0.03);
		Fx.particles(level, center, particle, 16, 0.5, 0.05);
	}

	/** Голова игрока-визуал с профилем/textures из конфига. */
	private static ItemStack orbHead(ModConfig.LightOrbs settings) {
		ItemStack stack = new ItemStack(Items.PLAYER_HEAD);
		try {
			UUID id = UUID.fromString(settings.headProfileId.trim());
			String texture = settings.headTexture.trim();
			PropertyMap properties = new PropertyMap(ImmutableMultimap.of(
					"textures", new Property("textures", texture)));
			GameProfile profile = new GameProfile(id, ORB_PROFILE_NAME, properties);
			stack.set(DataComponents.PROFILE, ResolvableProfile.createResolved(profile));
		} catch (RuntimeException ignored) {
			// Некорректный UUID/профиль — остаётся обычная голова, сфера всё равно появляется.
		}
		return stack;
	}

	/** Центрированный масштаб без ручных сдвигов по осям. */
	private static Transformation orbVisualTransformation(ModConfig.LightOrbs settings) {
		float scale = HEAD_BASE_SCALE * (float) Math.max(0.05, settings.displayScale);
		Matrix4f matrix = new Matrix4f().scale(scale, scale, scale);
		return new Transformation(matrix);
	}

	private static void breakOrb(Orb orb, ModConfig.LightOrbs settings) {
		ORBS.remove(orb);
		discardOrbEntities(orb);
		ParticleOptions particle = Fx.particle(settings.warmParticle, ParticleTypes.FLAME);
		Fx.particles(orb.level, orb.center, particle, 32, 1.0, 0.08);
		Fx.ring(orb.level, orb.ground.add(0.0, 0.2, 0.0), 2.2, 28, particle, 0.06);
		Fx.sound(orb.level, orb.center, Fx.sound(settings.breakSound, SoundEvents.GLASS_BREAK),
				SoundSource.PLAYERS, 1.4f, 1.1f);
		ZONES.add(new WarmZone(orb.level, orb.ground, settings.warmRadius, settings.warmDurationTicks));
	}

	/** Убирает все сферы и тёплые зоны (остановка ивента, старт кат-сцены, перезапуск сервера). */
	static void clear(MinecraftServer server) {
		for (Orb orb : ORBS) {
			discardOrbEntities(orb);
		}
		ORBS.clear();
		ZONES.clear();
		spawnTimer = 0;
		if (server != null) {
			for (ServerLevel level : server.getAllLevels()) {
				List<Entity> leftovers = new ArrayList<>();
				for (Entity entity : level.getAllEntities()) {
					if (isOrbEntity(entity)) {
						leftovers.add(entity);
					}
				}
				for (Entity entity : leftovers) {
					entity.discard();
				}
			}
		}
	}
}
