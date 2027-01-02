package com.serverbalance;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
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
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent.EnderPearl;

/**
 * Модуль pearl_clip_guard: защита от обхода стен и дверей через эндер-жемчуг.
 * <p>
 * Если точка приземления жемчуга (точка Б) внутри блока, в тесном зазоре
 * (окружена стенами с 3+ сторон) или вплотную к закрытой двери/люку/полублоку —
 * модуль ищет ближайшую безопасную точку В около Б в радиусе {@code relocate_radius}
 * (по умолчанию 2 блока), куда можно телепортироваться.
 * Телепортирует туда только если расстояние от точки броска А до В не больше,
 * чем от А до Б (иначе телепорт становится выгоднее броска).
 * Если подходящей точки нет — телепорт отменяется, жемчуг падает как предмет,
 * игроку наносится микро-урон.
 */
public class PearlClipGuardEvents {

    private static final Map<UUID, Vec3> PEARL_ORIGIN = new ConcurrentHashMap<>();

    /** Запоминает точку броска жемчуга (точка А). */
    @SubscribeEvent
    public void onPearlSpawn(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        if (!(event.getEntity() instanceof ThrownEnderpearl pearl)) {
            return;
        }
        PEARL_ORIGIN.put(pearl.getUUID(), pearl.position());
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

        Vec3 origin = PEARL_ORIGIN.remove(event.getPearlEntity().getUUID());
        Vec3 a = origin != null ? origin : event.getPrev(); // точка броска
        Vec3 b = new Vec3(tx, ty, tz);                       // точка попадания

        // Точка приёма в порядке — телепортируемся как есть.
        if (isSafeSpot(level, player, b)) {
            return;
        }

        // Ищем ближайшую безопасную точку В около Б, где
        // расстояние(A, В) <= расстояние(A, Б).
        if (BalanceConfig.bool("pearl_clip_guard", "relocate_enabled")) {
            double maxRadius = BalanceConfig.dbl("pearl_clip_guard", "relocate_radius");
            Vec3 snap = findSnap(level, player, a, b, maxRadius);
            if (snap != null) {
                event.setTargetX(snap.x);
                event.setTargetY(snap.y);
                event.setTargetZ(snap.z);
                return;
            }
        }

        // Некуда переставить — отменяем телепорт.
        event.setCanceled(true);

        // Жемчуг остаётся там, куда долетел (выпадает предметом — стандартное поведение при отмене).
        float damage = (float) BalanceConfig.dbl("pearl_clip_guard", "micro_damage");
        if (damage > 0.0f) {
            ((LivingEntity) player).hurtServer(level, level.damageSources().inWall(), damage);
        }
    }

    /**
     * Проверяет, можно ли телепортировать игрока в точку (x, y, z):
     * коллизионного блока нет, нет тесного зазора и примыкания к особым блокам.
     */
    private static boolean isSafeSpot(Level level, ServerPlayer player, double x, double y, double z) {
        EntityDimensions dims = player.getDimensions(Pose.STANDING);
        AABB box = dims.makeBoundingBox(x, y, z);
        if (!level.noCollision(player, box)) {
            return false;
        }
        BlockPos feet = BlockPos.containing(x, y, z);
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

            if (BalanceConfig.bool("pearl_clip_guard", "block_adjacent_special")) {
                if (specialBlock(level.getBlockState(f)) || specialBlock(level.getBlockState(h))) {
                    return false;
                }
            }
        }

        return !(BalanceConfig.bool("pearl_clip_guard", "block_tight_gap") && solidNeighbours >= 3);
    }

    private static boolean isSafeSpot(Level level, ServerPlayer player, Vec3 p) {
        return isSafeSpot(level, player, p.x, p.y, p.z);
    }

    /** Ищет безопасную точку В в радиусе radius около Б с ограничением |A-V| <= |A-B|. */
    private static Vec3 findSnap(Level level, ServerPlayer player, Vec3 a, Vec3 b, double radius) {
        double ab2 = a.distanceToSqr(b);
        double r = Math.ceil(radius);
        double bestSq = Double.MAX_VALUE;
        Vec3 best = null;
        final double step = 0.5;
        final double eps = 1e-6;

        for (double dx = -r; dx <= r; dx += step) {
            for (double dy = -r; dy <= r; dy += step) {
                for (double dz = -r; dz <= r; dz += step) {
                    if (dx * dx + dy * dy + dz * dz > radius * radius + eps) {
                        continue;
                    }
                    Vec3 c = new Vec3(b.x + dx, b.y + dy, b.z + dz);
                    if (c.distanceToSqr(a) > ab2 + 0.05) {
                        continue;
                    }
                    BlockPos pos = BlockPos.containing(c.x, c.y, c.z);
                    if (!level.hasChunkAt(pos.getX(), pos.getZ())) {
                        continue;
                    }
                    if (!isSafeSpot(level, player, c)) {
                        continue;
                    }
                    double sq = c.distanceToSqr(b);
                    if (sq < bestSq - eps) {
                        bestSq = sq;
                        best = c;
                    }
                }
            }
        }
        return best;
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
