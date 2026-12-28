package com.serverbalance.mixin;

import com.serverbalance.BalanceConfig;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Под лавой, как и под водой, тратится запас лёгких.
 * Инжект в LivingEntity.tick(): если сущность в лаве (и не в воде), уменьшает
 * запас воздуха раз в настраиваемый интервал тиков.
 */
@Mixin(LivingEntity.class)
public class LavaAirSupplyMixin {

    @Inject(method = "tick", at = @At("HEAD"))
    private void sb$onLivingTick(CallbackInfo ci) {
        LivingEntity le = (LivingEntity) (Object) this;
        if (!BalanceConfig.bool("lava_air", "enabled")) {
            return;
        }
        if (!le.isInLava()) {
            return;
        }
        if (le.isInWater()) {
            return;
        }
        if (BalanceConfig.bool("lava_air", "players_only") && !(le instanceof ServerPlayer)) {
            return;
        }
        int interval = BalanceConfig.integer("lava_air", "tick_interval");
        if (interval > 1 && le.tickCount % interval != 0) {
            return;
        }
        int air = le.getAirSupply();
        if (air > 0) {
            le.setAirSupply(air - 1);
        }
    }
}
