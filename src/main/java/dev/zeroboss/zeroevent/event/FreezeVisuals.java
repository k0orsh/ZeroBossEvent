package dev.zeroboss.zeroevent.event;

import com.mojang.math.Transformation;
import dev.zeroboss.zeroevent.util.Fx;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Визуальные эффекты замерзания игроков: рыхлый снег и ледяной Block Display.
 * Вынесено из {@link EventController}, чтобы логика мерзлоты не разрасталась.
 */
final class FreezeVisuals {
	/** Насколько лёд выступает за габариты игрока с каждой стороны (было 0.9 по ширине). */
	private static final float ICE_MARGIN = 0.2f;
	private static final float BASE_WIDTH = 0.9f;

	private static final Map<UUID, Display.BlockDisplay> ICE_DISPLAYS = new HashMap<>();

	private FreezeVisuals() {
	}

	/** Эффект рыхлого снега: обморожение и ледяная корка на клиенте. */
	static void applyPowderFreeze(ServerPlayer player) {
		player.setIsInPowderSnow(true);
		if (player.getTicksFrozen() < 140) {
			player.setTicksFrozen(140);
		}
	}

	static void clearPowderFreeze(ServerPlayer player) {
		if (player == null) {
			return;
		}
		player.setIsInPowderSnow(false);
		if (player.getTicksFrozen() > 0) {
			player.setTicksFrozen(0);
		}
	}

	/** Block Display льда вокруг замерзающего игрока; удаляется при смерти/очистке. */
	static void ensureIceDisplay(ServerPlayer player) {
		if (!(player.level() instanceof ServerLevel level)) {
			return;
		}
		UUID id = player.getUUID();
		Display.BlockDisplay display = ICE_DISPLAYS.get(id);
		float height = Math.max(1.0f, player.getBbHeight());
		float width = BASE_WIDTH + ICE_MARGIN * 2.0f;
		float depth = width;
		float totalHeight = height + ICE_MARGIN * 2.0f;
		if (display == null || display.isRemoved() || display.level() != level) {
			if (display != null) {
				display.discard();
			}
			display = new Display.BlockDisplay(EntityType.BLOCK_DISPLAY, level);
			display.setBlockState(Blocks.ICE.defaultBlockState());
			// Модель блока занимает 0..1 по осям: центрируем по X/Z и опускаем на -0.2,
			// чтобы лёд выступал на 0.2 со всех сторон (ширина 1.3, высота +0.4).
			display.setTransformation(new Transformation(
					new Vector3f(-width * 0.5f, -ICE_MARGIN, -depth * 0.5f),
					new Quaternionf(),
					new Vector3f(width, totalHeight, depth),
					new Quaternionf()));
			display.setNoGravity(true);
			display.setInvulnerable(true);
			display.setSilent(true);
			display.setPos(player.getX(), player.getY(), player.getZ());
			level.addFreshEntity(display);
			ICE_DISPLAYS.put(id, display);
		} else {
			display.setPos(player.getX(), player.getY(), player.getZ());
		}
	}

	static void removeIceDisplay(UUID id) {
		Display.BlockDisplay display = ICE_DISPLAYS.remove(id);
		if (display != null) {
			display.discard();
		}
	}

	static void clearIceDisplays() {
		for (Display.BlockDisplay display : ICE_DISPLAYS.values()) {
			if (display != null) {
				display.discard();
			}
		}
		ICE_DISPLAYS.clear();
	}

	/** Убирает весь лёд, эффект рыхлого снега и теги замерзания (смерть, старт кат-сцены, cleanup). */
	static void clearFreezeVisuals(MinecraftServer server) {
		clearIceDisplays();
		if (server != null) {
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				clearPowderFreeze(player);
				player.removeTag(EventController.FROZEN_TAG);
				player.removeTag(EventController.SHOCK_TAG);
			}
		}
	}

	/** Вспышка и звук в момент сковывания льдом. */
	static void playFreezeBurst(Vec3 anchor, ServerLevel level) {
		Vec3 at = anchor.add(0.0, 1.0, 0.0);
		Fx.particles(level, at, ParticleTypes.SNOWFLAKE, 30, 0.8, 0.04);
		Fx.particles(level, at, ParticleTypes.WHITE_ASH, 16, 0.6, 0.03);
		Fx.ring(level, anchor.add(0.0, 0.2, 0.0), 1.0, 18, ParticleTypes.SNOWFLAKE, 0.01);
		Fx.sound(level, at, SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 0.9f, 1.2f);
		Fx.sound(level, at, SoundEvents.GLASS_PLACE, SoundSource.BLOCKS, 1.4f, 1.4f);
	}
}
