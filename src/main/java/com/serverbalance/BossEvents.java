package com.serverbalance;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/** Boss protections: anti-stuck in bedrock, anti suffocation, explosion/bed abuse, dragon vs endermen. */
public class BossEvents {

    private static boolean isBoss(Entity entity) {
        return entity instanceof WitherBoss || entity instanceof EnderDragon || entity instanceof Warden;
    }

    private static boolean isExplosion(DamageSource source) {
        return source.is(DamageTypeTags.IS_EXPLOSION)
                || source.is(DamageTypes.EXPLOSION)
                || source.is(DamageTypes.PLAYER_EXPLOSION)
                || source.is(DamageTypes.BAD_RESPAWN_POINT)
                || source.is(DamageTypes.FIREWORKS)
                || source.is(DamageTypes.WIND_CHARGE);
    }

    @SubscribeEvent
    public void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (!BalanceConfig.bool("bosses", "enabled")) {
            return;
        }
        LivingEntity entity = event.getEntity();
        DamageSource source = event.getSource();

        if (isBoss(entity)) {
            if (BalanceConfig.bool("bosses", "antistuck_enabled")
                    && (source.is(DamageTypes.IN_WALL) || source.is(DamageTypes.CRAMMING))) {
                event.setCanceled(true);
                return;
            }
            if (BalanceConfig.bool("bosses", "immune_explosions") && isExplosion(source)) {
                event.setCanceled(true);
                return;
            }
        }

        // Ender dragon must not be able to hurt endermen (unless explicitly enabled).
        if (entity instanceof Enderman && !BalanceConfig.bool("bosses", "dragon_hurts_endermen")) {
            if (source.getEntity() instanceof EnderDragon || source.getDirectEntity() instanceof EnderDragon
                    || source.is(DamageTypes.DRAGON_BREATH)) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent
    public void onExplosionStart(ExplosionEvent.Start event) {
        if (!BalanceConfig.bool("bosses", "enabled") || !BalanceConfig.bool("bosses", "disable_bed_explosions")) {
            return;
        }
        if (event.getExplosion().getDamageSource().is(DamageTypes.BAD_RESPAWN_POINT)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onEntityTick(EntityTickEvent.Post event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof WitherBoss || entity instanceof EnderDragon)) {
            return;
        }
        if (entity.level().isClientSide() || !BalanceConfig.bool("bosses", "enabled")
                || !BalanceConfig.bool("bosses", "antistuck_enabled")) {
            return;
        }
        int interval = BalanceConfig.integer("bosses", "antistuck_interval_ticks");
        if (interval > 0 && entity.tickCount % interval != 0) {
            return;
        }
        if (!isStuck(entity)) {
            return;
        }
        relocate(entity);
    }

    private static boolean isStuck(Entity entity) {
        Level level = entity.level();
        if (entity.isInWall() || entity.getY() < level.getMinY() + 0.5) {
            return true;
        }
        BlockPos feet = entity.blockPosition();
        BlockPos eyes = BlockPos.containing(entity.getEyePosition());
        return level.getBlockState(feet).is(Blocks.BEDROCK) || level.getBlockState(eyes).is(Blocks.BEDROCK);
    }

    private static void relocate(Entity entity) {
        Level level = entity.level();
        BlockPos base = entity.blockPosition();
        for (int dy = 1; dy <= 24; dy++) {
            BlockPos target = base.above(dy);
            if (!level.isEmptyBlock(target) || !level.isEmptyBlock(target.above())) {
                continue;
            }
            var box = entity.getBoundingBox().move(0.0, target.getY() - entity.getY(), 0.0);
            if (level.noCollision(entity, box)) {
                entity.teleportTo(base.getX() + 0.5, target.getY(), base.getZ() + 0.5);
                entity.setDeltaMovement(Vec3.ZERO);
                entity.resetFallDistance();
                return;
            }
        }
    }
}
