package com.serverbalance.mixin;

import com.serverbalance.BalanceConfig;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingBreatheEvent;

/**
 * Под лавой, как и под водой, тратится запас лёгких.
 * Слушаем LivingBreatheEvent и уменьшаем воздух, если сущность в лаве.
 */
public class LavaAirSupplyMixin {

    @SubscribeEvent
    public static void onLivingBreathe(LivingBreatheEvent event) {
        if (!BalanceConfig.bool("lava_air", "enabled")) {
            return;
        }
        LivingEntity entity = event.getEntity();
        if (!entity.isInLava()) {
            return;
        }
        if (entity.isInWater()) {
            return;
        }
        if (BalanceConfig.bool("lava_air", "players_only") && !(entity instanceof ServerPlayer)) {
            return;
        }
        int interval = BalanceConfig.integer("lava_air", "tick_interval");
        if (interval > 1 && entity.tickCount % interval != 0) {
            return;
        }
        // Увеличиваем потребление воздуха
        event.setConsumeAirAmount(event.getConsumeAirAmount() + 1);
    }
}
