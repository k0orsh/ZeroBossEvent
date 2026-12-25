package dev.zeroboss.zeroevent.mixin;

import dev.zeroboss.zeroevent.event.EventController;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.PortalProcessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Босс не может пройти через порталы Нижнего мира и Края. */
@Mixin(PortalProcessor.class)
public abstract class PortalProcessorMixin {
	@Inject(method = "processPortalTeleportation", at = @At("HEAD"), cancellable = true)
	private void zeroboss$blockBossPortal(ServerLevel level, Entity entity, boolean isPortal,
			CallbackInfoReturnable<Boolean> cir) {
		if (entity != null && entity.getTags().contains(EventController.BOSS_TAG)) {
			cir.setReturnValue(false);
		}
	}
}
