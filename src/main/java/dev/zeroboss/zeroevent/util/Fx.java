package dev.zeroboss.zeroevent.util;

import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.ExplosionParticleInfo;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Безопасное преобразование ID из конфига в частицы и звуки с кэшированием реестров. */
public final class Fx {
	private static final Map<String, Optional<ParticleOptions>> PARTICLE_CACHE = new ConcurrentHashMap<>();
	private static final Map<String, Optional<SoundEvent>> SOUND_CACHE = new ConcurrentHashMap<>();

	private Fx() {
	}

	public static ParticleOptions particle(String id, ParticleOptions fallback) {
		if (id == null || id.isBlank()) {
			return fallback;
		}
		String key = id.trim();
		Optional<ParticleOptions> cached = PARTICLE_CACHE.computeIfAbsent(key, k -> {
			try {
				Identifier parsed = Identifier.tryParse(k);
				if (parsed == null) {
					return Optional.empty();
				}
				Object value = BuiltInRegistries.PARTICLE_TYPE.getOptional(parsed).orElse(null);
				return value instanceof ParticleOptions options ? Optional.of(options) : Optional.empty();
			} catch (RuntimeException ignored) {
				return Optional.empty();
			}
		});
		return cached.orElse(fallback);
	}

	public static SoundEvent sound(String id, SoundEvent fallback) {
		if (id == null || id.isBlank()) {
			return fallback;
		}
		String key = id.trim();
		Optional<SoundEvent> cached = SOUND_CACHE.computeIfAbsent(key, k -> {
			try {
				Identifier parsed = Identifier.tryParse(k);
				if (parsed == null) {
					return Optional.empty();
				}
				Registry<SoundEvent> registry = BuiltInRegistries.SOUND_EVENT;
				return registry.getOptional(parsed);
			} catch (RuntimeException ignored) {
				return Optional.empty();
			}
		});
		return cached.orElse(fallback);
	}

	public static void particles(ServerLevel level, Vec3 pos, ParticleOptions type, int count, double spread, double speed) {
		if (level == null || type == null || count <= 0) {
			return;
		}
		level.sendParticles(type, pos.x, pos.y, pos.z, count, spread, spread, spread, speed);
	}

	/** Ровное кольцо частиц — ограничено по числу пакетов для снижения сетевой нагрузки. */
	public static void ring(ServerLevel level, Vec3 center, double radius, int points, ParticleOptions type, double speed) {
		if (level == null || center == null || type == null || points <= 0 || radius <= 0.0) {
			return;
		}
		int actualPoints = Math.min(points, 16);
		int countPerPoint = Math.max(1, points / actualPoints);
		for (int i = 0; i < actualPoints; i++) {
			double angle = Math.PI * 2.0 * i / actualPoints;
			double x = center.x + Math.cos(angle) * radius;
			double z = center.z + Math.sin(angle) * radius;
			level.sendParticles(type, x, center.y, z, countPerPoint, 0.04, 0.06, 0.04, speed);
		}
	}

	/** Линия частиц между двумя точками — ограничена по числу пакетов. */
	public static void line(ServerLevel level, Vec3 from, Vec3 to, int points, ParticleOptions type, double speed) {
		if (level == null || from == null || to == null || type == null || points <= 0) {
			return;
		}
		int actualPoints = Math.min(points, 10);
		int countPerPoint = Math.max(1, points / actualPoints);
		Vec3 delta = to.subtract(from);
		for (int i = 0; i < actualPoints; i++) {
			double t = actualPoints == 1 ? 0.5 : i / (double) (actualPoints - 1);
			Vec3 point = from.add(delta.scale(t));
			level.sendParticles(type, point.x, point.y, point.z, countPerPoint, 0.03, 0.03, 0.03, speed);
		}
	}

	/** Визуальная молния без урона, пожара и разрушений. */
	public static void lightning(ServerLevel level, Vec3 pos) {
		if (level == null || pos == null) {
			return;
		}
		LightningBolt bolt = new LightningBolt(EntityType.LIGHTNING_BOLT, level);
		bolt.setVisualOnly(true);
		bolt.snapTo(pos.x, pos.y, pos.z);
		level.addFreshEntity(bolt);
	}

	/**
	 * Клиентская «тряска камеры» и вспышка взрыва без урона и разрушения блоков.
	 * Звук намеренно пустой: звуковое сопровождение остаётся за конфигом.
	 */
	public static void shake(ServerLevel level, Vec3 center, float radius, ParticleOptions particle) {
		if (level == null || center == null || radius <= 0.0f) {
			return;
		}
		ParticleOptions type = particle == null ? ParticleTypes.EXPLOSION : particle;
		Holder<SoundEvent> sound = BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.EMPTY);
		ClientboundExplodePacket packet = new ClientboundExplodePacket(
				center, radius, 0, Optional.empty(), type, sound,
				WeightedList.<ExplosionParticleInfo>of());
		for (ServerPlayer player : level.players()) {
			if (player.connection != null && player.distanceToSqr(center) <= 128.0 * 128.0) {
				player.connection.send(packet);
			}
		}
	}

	public static void sound(ServerLevel level, Vec3 pos, SoundEvent sound, SoundSource source, float volume, float pitch) {
		if (level == null || sound == null) {
			return;
		}
		level.playSound(null, pos.x, pos.y, pos.z, sound, source, volume, pitch);
	}
}
