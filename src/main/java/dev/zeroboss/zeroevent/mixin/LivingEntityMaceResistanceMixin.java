package dev.zeroboss.zeroevent.mixin;

import dev.zeroboss.zeroevent.event.EventController;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Снижает входящий урон по боссу от булавы согласно {@code boss.maceDamageReductionPercent}.
 * Использует {@link ModifyVariable} на входе {@code hurtServer}, сохраняя ванильную
 * механику удара, звуки и события урона без повторного вызова.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMaceResistanceMixin {
	@ModifyVariable(method = "hurtServer", at = @At("HEAD"), argsOnly = true)
	private float zeroboss$reduceMaceDamage(float amount, ServerLevel level, DamageSource source) {
		return EventController.adjustBossDamage((LivingEntity) (Object) this, source, amount);
	}
}
