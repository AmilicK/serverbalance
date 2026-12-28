package com.serverbalance;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.chicken.Chicken;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.BabyEntitySpawnEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Модуль crowd — «теснота».
 * Если в одном блоке стоит больше max_per_block мобов (по умолчанию 4), это теснота:
 *  - лут с убитых мобов выпадает с шансом loot_chance_pct процентов (по умолчанию 10);
 *  - дружелюбные мобы не размножаются (BabyEntitySpawnEvent отменяется);
 *  - курицы не несут яйца (eggTime не уменьшается, пока курица в тесноте).
 */
public class CrowdEvents {

    private static boolean enabled() {
        return BalanceConfig.bool("crowd", "enabled");
    }

    /** Сколько мобов (не игроков) стоит в том же блоке, что и сущность. */
    public static int mobsInBlock(Entity entity, Level level) {
        AABB box = new AABB(
                Math.floor(entity.getX()), Math.floor(entity.getY()), Math.floor(entity.getZ()),
                Math.floor(entity.getX()) + 1.0, Math.floor(entity.getY()) + 1.0, Math.floor(entity.getZ()) + 1.0);
        return level.getEntities(entity, box, e -> e instanceof Mob && e.isAlive()).size() + 1;
    }

    /** Теснота: в блоке больше max_per_block мобов (включая саму сущность). */
    public static boolean isCrowded(Entity entity, Level level) {
        return mobsInBlock(entity, level) > BalanceConfig.integer("crowd", "max_per_block");
    }

    @SubscribeEvent
    public void onDrops(LivingDropsEvent event) {
        if (!enabled() || !BalanceConfig.bool("crowd", "loot_chance")) {
            return;
        }
        if (!(event.getEntity() instanceof Mob mob)) {
            return;
        }
        if (mob.level().isClientSide()) {
            return;
        }
        if (!isCrowded(mob, mob.level())) {
            return;
        }
        double chance = BalanceConfig.dbl("crowd", "loot_chance_pct") / 100.0;
        if (mob.getRandom().nextDouble() >= chance) {
            event.getDrops().clear();
        }
    }

    @SubscribeEvent
    public void onBabySpawn(BabyEntitySpawnEvent event) {
        if (!enabled() || !BalanceConfig.bool("crowd", "stop_breeding")) {
            return;
        }
        if (event.getParentA().level().isClientSide()) {
            return;
        }
        if (isCrowded(event.getParentA(), event.getParentA().level())
                || isCrowded(event.getParentB(), event.getParentB().level())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onEntityTick(EntityTickEvent.Pre event) {
        if (!enabled() || !BalanceConfig.bool("crowd", "chicken_eggs")) {
            return;
        }
        if (!(event.getEntity() instanceof Chicken chicken)) {
            return;
        }
        if (chicken.level().isClientSide() || !chicken.isAlive()) {
            return;
        }
        if (isCrowded(chicken, chicken.level())) {
            // Не даём eggTime дойти до нуля: курица не снесёт яйцо, пока в тесноте.
            if (chicken.eggTime < 6000) {
                chicken.eggTime = 6000;
            }
        }
    }
}
