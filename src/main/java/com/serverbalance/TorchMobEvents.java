package com.serverbalance;

import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Модуль torch_mobs — мобы и факелы.
 * Криперы, скелеты и зомби с шансом тянутся к ближайшему факелу (идут к нему вместо
 * обычного блуждания, когда их никто не атакует). Зомби с шансом может разломить один
 * факел за всю жизнь, если стоит в упор (уровень головы или ног) и поблизости не виден игрок.
 *
 * <p>Поиск ведётся только по загруженным чанкам (hasChunkAt принимает блоки и сам
 * переводит их в чанки) и ограничен бюджетом позиций за один проход.</p>
 */
public final class TorchMobEvents {

    private static final String TAG_SEEKER = "sb_torch_seeker";
    private static final String TAG_BREAKER = "sb_torch_breaker";
    private static final String TAG_BROKEN = "sb_torch_broken";

    /** Целевые мобы: только враждебные из описания механики (не животные и не жители). */
    private static final Set<Class<? extends Mob>> TARGET_MOBS = Set.of(
            Zombie.class, AbstractSkeleton.class, Creeper.class);

    /** Бюджет позиций за один поиск (защита от больших радиусов: 33x33x7 = 7623). */
    private static final int MAX_SEEK_POSITIONS = 8192;

    public TorchMobEvents() {
    }

    @SubscribeEvent
    public void onEntityTick(EntityTickEvent.Post event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof Mob mob) || !isTargetMob(mob)) {
            return;
        }
        if (entity.level().isClientSide()) {
            return;
        }
        if (!BalanceConfig.bool("torch_mobs", "enabled")) {
            return;
        }

        long tick = mob.tickCount;

        // Назначаем поведение разово при первом тике
        var pd = mob.getPersistentData();
        if (!pd.contains(TAG_SEEKER)) {
            boolean seeker = mob.getRandom().nextDouble() < BalanceConfig.dbl("torch_mobs", "torch_seek_chance");
            pd.putBoolean(TAG_SEEKER, seeker);
            if (mob instanceof Zombie) {
                pd.putBoolean(TAG_BREAKER, mob.getRandom().nextDouble() < BalanceConfig.dbl("torch_mobs", "zombie_break_chance"));
            }
        }

        // Разлом факела — свой период, не вложенный в период поиска.
        if (mob instanceof Zombie zombie && pd.getBoolean(TAG_BREAKER).orElse(false) && !pd.getBoolean(TAG_BROKEN).orElse(false)) {
            int bperiod = Math.max(1, BalanceConfig.integer("torch_mobs", "break_period_ticks"));
            if ((tick - (mob.getId() % bperiod)) % bperiod == 0) {
                tryBreakTorch(zombie);
            }
        }

        int period = Math.max(1, BalanceConfig.integer("torch_mobs", "tick_period_ticks"));
        if ((tick - (mob.getId() % period)) % period != 0) {
            return;
        }

        if (pd.getBoolean(TAG_SEEKER).orElse(false) && mob.getTarget() == null) {
            seekTorch(mob);
        }
    }

    private static boolean isTargetMob(Mob mob) {
        for (Class<? extends Mob> clazz : TARGET_MOBS) {
            if (clazz.isInstance(mob)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isTorch(Block block) {
        return block == Blocks.TORCH || block == Blocks.WALL_TORCH
                || block == Blocks.SOUL_TORCH || block == Blocks.SOUL_WALL_TORCH
                || block == Blocks.REDSTONE_TORCH || block == Blocks.REDSTONE_WALL_TORCH;
    }

    private static void seekTorch(Mob mob) {
        double radius = BalanceConfig.dbl("torch_mobs", "torch_seek_radius");
        int vSpan = BalanceConfig.integer("torch_mobs", "torch_seek_vertical");
        double r = Math.ceil(radius);
        int x0 = mob.getBlockX();
        int y0 = mob.getBlockY();
        int z0 = mob.getBlockZ();
        Level level = mob.level();

        double bestSq = radius * radius;
        BlockPos best = null;
        BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();
        int budget = MAX_SEEK_POSITIONS;

        for (int x = -(int) r; x <= r; x++) {
            int bx = x0 + x;
            for (int z = -(int) r; z <= r; z++) {
                int bz = z0 + z;
                if (budget <= 0) {
                    return;
                }
                // Быстрая проверка загруженности чанка; hasChunkAt ждёт блоки и сам
                // переводит их в координаты чанков (двойной сдвиг bx>>4 давал чужой чанк).
                if (!level.hasChunkAt(bx, bz)) {
                    continue;
                }
                for (int y = -vSpan; y <= vSpan; y++) {
                    budget--;
                    mutable.set(bx, y0 + y, bz);
                    if (!isTorch(level.getBlockState(mutable).getBlock())) {
                        continue;
                    }
                    double sq = x * x + z * z + y * y * 0.25;
                    if (sq < bestSq) {
                        bestSq = sq;
                        best = mutable.immutable();
                    }
                }
            }
        }

        if (best != null) {
            PathNavigation nav = mob.getNavigation();
            nav.moveTo(best.getX() + 0.5, best.getY(), best.getZ() + 0.5, 1.0);
        }
    }

    private static void tryBreakTorch(Zombie zombie) {
        double radius = BalanceConfig.dbl("torch_mobs", "zombie_break_radius");
        int playerRadius = BalanceConfig.integer("torch_mobs", "player_check_radius");
        Level level = zombie.level();

        // Зомби не ломает факел, если видит игрока поблизости
        if (playerRadius > 0 && level instanceof ServerLevel sl) {
            for (ServerPlayer player : sl.getServer().getPlayerList().getPlayers()) {
                if (player.distanceToSqr(zombie) < playerRadius * playerRadius
                        && zombie.getSensing().hasLineOfSight(player)) {
                    return;
                }
            }
        }

        int feetY = zombie.getBlockY();
        int headY = feetY + 1;
        int x0 = zombie.getBlockX();
        int z0 = zombie.getBlockZ();
        int rr = (int) Math.ceil(radius);
        double rsq = radius * radius;
        BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();

        for (int dx = -rr; dx <= rr; dx++) {
            int bx = x0 + dx;
            for (int dz = -rr; dz <= rr; dz++) {
                if (dx * dx + dz * dz > rsq) {
                    continue;
                }
                int bz = z0 + dz;
                if (!level.hasChunkAt(bx, bz)) {
                    continue;
                }
                for (int y : new int[]{feetY, headY}) {
                    mutable.set(bx, y, bz);
                    BlockState st = level.getBlockState(mutable);
                    if (!isTorch(st.getBlock())) {
                        continue;
                    }
                    double hdx = bx - zombie.getX();
                    double hdz = bz - zombie.getZ();
                    if (hdx * hdx + hdz * hdz > rsq) {
                        continue;
                    }
                    // С 95% шансом факел не дропается на землю — зомби подбирает его в руку.
                    if (zombie.getRandom().nextDouble() < 0.95) {
                        level.destroyBlock(mutable.immutable(), false, zombie, 11);
                        ItemStack torch = new ItemStack(st.getBlock());
                        zombie.setItemSlot(EquipmentSlot.MAINHAND, torch);
                    } else {
                        level.destroyBlock(mutable.immutable(), true, zombie, 11);
                    }
                    zombie.getPersistentData().putBoolean(TAG_BROKEN, true);
                    return;
                }
            }
        }
    }
}
