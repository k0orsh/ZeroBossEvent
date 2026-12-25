package dev.zeroboss.zeroevent.mixin;

import dev.zeroboss.zeroevent.event.EventController;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Во время кат-сцены наблюдатели не должны видеть друг друга.
 * Перехватываем начало отслеживания сущности игроком и не даём добавить
 * «лишнего» наблюдателя в список видимых.
 */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public abstract class ChunkMapTrackedEntityMixin {
	@Shadow
	@Final
	Entity entity;

	@Shadow
	public abstract void removePlayer(ServerPlayer player);

	@Inject(method = "updatePlayer", at = @At("HEAD"), cancellable = true)
	private void zeroboss$hideOtherSpectators(ServerPlayer player, CallbackInfo ci) {
		if (EventController.shouldHide(this.entity, player)) {
			this.removePlayer(player);
			ci.cancel();
		}
	}
}
