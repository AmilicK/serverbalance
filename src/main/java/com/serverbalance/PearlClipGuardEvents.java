package com.serverbalance;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent.EnderPearl;

/**
 * Модуль pearl_clip_guard: защита от обхода стен и дверей через эндер-жемчуг.
 * Если точка приземления жемчуга находится внутри блока, в тесном зазоре
 * (окружена стенами с 3+ сторон) или вплотную к закрытой двери/люку/полублоку,
 * телепорт отменяется, жемчуг падает как предмет, а игроку наносится микро-урон.
 */
public class PearlClipGuardEvents {

    public PearlClipGuardEvents() {
    }

    @SubscribeEvent
    public void onPearlTeleport(EnderPearl event) {
        if (!BalanceConfig.bool("pearl_clip_guard", "enabled")) {
            return;
        }
        if (event.isCanceled()) {
            return;
        }

        ServerPlayer player = event.getPlayer();
        ServerLevel level = event.getTargetLevel();
        double tx = event.getTargetX();
        double ty = event.getTargetY();
        double tz = event.getTargetZ();

        boolean cancel = false;

        // 1. Точка приземления внутри коллизионного блока — телепортировать туда нельзя.
        EntityDimensions dims = player.getDimensions(Pose.STANDING);
        AABB box = dims.makeBoundingBox(tx, ty, tz);
        if (!level.noCollision(player, box)) {
            cancel = true;
        } else {
            BlockPos feet = BlockPos.containing(tx, ty, tz);
            BlockPos head = feet.above();
            int solidNeighbours = 0;

            for (Direction dir : Direction.values()) {
                if (dir == Direction.UP || dir == Direction.DOWN) {
                    continue;
                }
                BlockPos f = feet.relative(dir);
                BlockPos h = head.relative(dir);
                VoxelShape fShape = level.getBlockState(f).getCollisionShape(level, f, CollisionContext.empty());
                VoxelShape hShape = level.getBlockState(h).getCollisionShape(level, h, CollisionContext.empty());

                if (!fShape.isEmpty()) {
                    solidNeighbours++;
                }

                // 2a. Вплотную к закрытой двери / люку / полублоку (по бокам и над головой).
                if (BalanceConfig.bool("pearl_clip_guard", "block_adjacent_special")) {
                    if (specialBlock(level.getBlockState(f)) || specialBlock(level.getBlockState(h))) {
                        cancel = true;
                    }
                }
            }

            // 2b. Тесный зазор: surrounded by solid blocks on 3+ horizontal sides.
            if (BalanceConfig.bool("pearl_clip_guard", "block_tight_gap") && solidNeighbours >= 3) {
                cancel = true;
            }
        }

        if (cancel) {
            event.setCanceled(true);

            // Жемчуг остаётся там, куда долетел (выпадает предметом — стандартное поведение при отмене).
            float damage = (float) BalanceConfig.dbl("pearl_clip_guard", "micro_damage");
            if (damage > 0.0f) {
                ((LivingEntity) player).hurtServer(level, level.damageSources().inWall(), damage);
            }
        }
    }

    private static boolean specialBlock(net.minecraft.world.level.block.state.BlockState state) {
        if (state == null || state.isAir()) {
            return false;
        }
        var block = state.getBlock();
        if (block instanceof DoorBlock door) {
            return !state.getValue(DoorBlock.OPEN);
        }
        if (block instanceof TrapDoorBlock trap) {
            return !state.getValue(TrapDoorBlock.OPEN);
        }
        if (block instanceof SlabBlock) {
            return state.getValue(SlabBlock.TYPE) != SlabType.DOUBLE;
        }
        return false;
    }
}
