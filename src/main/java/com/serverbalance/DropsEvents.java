package com.serverbalance;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.monster.zombie.ZombifiedPiglin;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent;

/** Iron golems and zombified piglins drop nothing unless a player killed them. */
public class DropsEvents {

    private static boolean requiresPlayer(net.minecraft.world.entity.LivingEntity entity) {
        if (!BalanceConfig.bool("drops", "enabled")) {
            return false;
        }
        if (entity instanceof IronGolem) {
            return BalanceConfig.bool("drops", "iron_golem_requires_player");
        }
        if (entity instanceof ZombifiedPiglin) {
            return BalanceConfig.bool("drops", "zombified_piglin_requires_player");
        }
        return false;
    }

    @SubscribeEvent
    public void onDrops(LivingDropsEvent event) {
        if (!requiresPlayer(event.getEntity())) {
            return;
        }
        DamageSource source = event.getSource();
        if (!(source.getEntity() instanceof Player)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onExperienceDrop(LivingExperienceDropEvent event) {
        if (!requiresPlayer(event.getEntity())) {
            return;
        }
        if (event.getAttackingPlayer() == null) {
            event.setCanceled(true);
        }
    }
}
