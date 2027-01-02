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
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent.EnderEntity;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Модуль block_cheese — «выкопал яму 3×1 и сиди в безопасности».
 * Если игрок бьёт опасного моба с возвышенности (выше моба на reach_threshold блоков)
 * или через узкий зазор (линия игрока→моб перекрыта блоками, удара достигает только
 * через щель), моб сбрасывает цель и отступает от игрока за пределы досягаемости.
 * Важно: моб не аггрится на этого игрока снова, пока тот не встанет на место, до
 * которого моб может достать (не выше досягаемости и не за зазором).
 * <p>
 * Эндермен и железный голем могут достать игрока выше себя на {@code reach_above}
 * блоков (по умолчанию 1.5). Эндермен не подходит к воде, если игрок в воде, и не
 * телепортируется в воду за таким игроком.
 */
public class BlockCheeseEvents {

    private static final class Retreat {
        UUID cheesePlayer;
        long nextPathAt;
    }

    private static final Map<UUID, Retreat> RETREATS = new ConcurrentHashMap<>();

    @SubscribeEvent
    public void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof Mob mob)) {
            return;
        }
        if (mob.level().isClientSide()) {
            return;
        }
        if (!BalanceConfig.bool("block_cheese", "enabled")) {
            return;
        }
        if (!isEligible(mob)) {
            return;
        }
        if (!(event.getSource().getEntity() instanceof Player player)) {
            return;
        }
        if (isElevationCheese(player, mob) || isGapCheese(player, mob)) {
            startRetreat(mob, player);
        }
    }

    private static boolean isEligible(Mob mob) {
        if (mob instanceof EnderDragon || mob instanceof WitherBoss) {
            return false;
        }
        return mob instanceof Enemy || mob instanceof IronGolem;
    }

    private static boolean isElevationCheese(Player player, Mob mob) {
        if (!BalanceConfig.bool("block_cheese", "elevation")) {
            return false;
        }
        double threshold = (mob instanceof Enderman || mob instanceof IronGolem)
                ? BalanceConfig.dbl("block_cheese", "reach_above")
                : BalanceConfig.dbl("block_cheese", "height_diff");
        return player.getY() - mob.getY() >= threshold;
    }

    private static boolean isGapCheese(Player player, Mob mob) {
        if (!BalanceConfig.bool("block_cheese", "narrow_gap")) {
            return false;
        }
        Level level = mob.level();
        Vec3 from = player.getEyePosition();
        Vec3 to = new Vec3(mob.getX(), mob.getY() + mob.getBbHeight() * 0.6, mob.getZ());
        Vec3 delta = to.subtract(from);
        double len = delta.length();
        if (len < 0.5) {
            return false;
        }
        Vec3 dir = delta.scale(1.0 / len);
        for (double t = 0.6; t < len - 0.4; t += 0.25) {
            Vec3 p = from.add(dir.scale(t));
            BlockPos pos = BlockPos.containing(p);
            BlockState state = level.getBlockState(pos);
            if (!state.getCollisionShape(level, pos).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** Моб может достать игрока: тот не выше досягаемости и не за зазором. */
    private static boolean canReach(Mob mob, Player player) {
        if (isElevationCheese(player, mob)) {
            return false;
        }
        return !isGapCheese(player, mob);
    }

    private static void startRetreat(Mob mob, Player cheeser) {
        long now = mob.level().getGameTime();
        Retreat r = RETREATS.computeIfAbsent(mob.getUUID(), k -> new Retreat());
        r.cheesePlayer = cheeser.getUUID();
        r.nextPathAt = 0L;
        mob.setTarget(null);
    }

    /**
     * Моб отходит от читера и игнорирует его, пока игрок не встанет на место,
     * до которого моб может достать.
     */
    @SubscribeEvent
    public void onEntityTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Mob mob)) {
            return;
        }
        if (mob.level().isClientSide()) {
            return;
        }
        if (!BalanceConfig.bool("block_cheese", "enabled")) {
            return;
        }

        tickEndermanWater(mob);

        Retreat r = RETREATS.get(mob.getUUID());
        if (r == null) {
            return;
        }
        long now = mob.level().getGameTime();
        Level level = mob.level();

        ServerPlayer cheeser = level.getServer() != null
                ? level.getServer().getPlayerList().getPlayer(r.cheesePlayer)
                : null;
        boolean reachable = cheeser != null && canReach(mob, cheeser);
        if (reachable) {
            RETREATS.remove(mob.getUUID());
            return;
        }
        if (cheeser == null) {
            RETREATS.remove(mob.getUUID());
            return;
        }

        // Не аггримся на читера, пока он в недосягаемом месте.
        if (mob.getTarget() != null && mob.getTarget().getUUID().equals(r.cheesePlayer)) {
            mob.setTarget(null);
        }
        if (now < r.nextPathAt) {
            return;
        }
        r.nextPathAt = now + 10L;

        double dist = BalanceConfig.dbl("block_cheese", "retreat_distance");
        double dx = mob.getX() - cheeser.getX();
        double dz = mob.getZ() - cheeser.getZ();
        double len = Math.hypot(dx, dz);
        if (len < 0.1) {
            double a = mob.getRandom().nextDouble() * Math.PI * 2.0;
            dx = Math.cos(a);
            dz = Math.sin(a);
            len = 1.0;
        }
        double tx = mob.getX() + dx / len * dist;
        double tz = mob.getZ() + dz / len * dist;
        double ty = groundY(level, tx, tz, mob.getBlockY());
        mob.getNavigation().moveTo(tx, ty, tz, BalanceConfig.dbl("block_cheese", "retreat_speed"));
    }

    /**
     * Эндермен не подходит к воде, если игрок в воде: не шагает в воду и не
     * телепортируется туда за игроком; если очутился в воде — уходит на сушу.
     */
    private static void tickEndermanWater(Mob mob) {
        if (!(mob instanceof Enderman enderman)) {
            return;
        }
        if (!BalanceConfig.bool("block_cheese", "enderman_water_avoid")) {
            return;
        }
        LivingEntity target = enderman.getTarget();
        if (!(target instanceof Player player)) {
            return;
        }
        if (!player.isInWater()) {
            return;
        }
        if (!enderman.level().hasChunkAt(enderman.getBlockX(), enderman.getBlockZ())) {
            return;
        }
        BlockPos feet = BlockPos.containing(enderman.getX(), enderman.getY(), enderman.getZ());
        if (!enderman.level().getFluidState(feet).is(FluidTags.WATER)) {
            enderman.getNavigation().stop();
            return;
        }
        // Уже в воде — выбираем ближайшую сухую клетку и уходим.
        BlockPos dry = findDrySpot(enderman, 4);
        if (dry != null) {
            enderman.getNavigation().moveTo(dry.getX() + 0.5, dry.getY() + 1.0, dry.getZ() + 0.5, 1.2);
        } else {
            enderman.getNavigation().stop();
        }
    }

    private static BlockPos findDrySpot(Mob mob, int radius) {
        Level level = mob.level();
        int x0 = mob.getBlockX();
        int y0 = mob.getBlockY();
        int z0 = mob.getBlockZ();
        BlockPos best = null;
        double bestSq = Double.MAX_VALUE;
        BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                mutable.set(x0 + dx, y0, z0 + dz);
                if (!level.hasChunkAt(mutable.getX(), mutable.getZ())) {
                    continue;
                }
                BlockState feetState = level.getBlockState(mutable);
                BlockState above = level.getBlockState(mutable.above());
                if (feetState.getCollisionShape(level, mutable, CollisionContext.empty()).isEmpty()) {
                    continue;
                }
                if (level.getFluidState(mutable).is(FluidTags.WATER)) {
                    continue;
                }
                if (!above.getCollisionShape(level, mutable.above(), CollisionContext.empty()).isEmpty()) {
                    continue;
                }
                double sq = dx * dx + dz * dz;
                if (sq < bestSq) {
                    bestSq = sq;
                    best = mutable.immutable();
                }
            }
        }
        return best;
    }

    /**
     * Эндермен не телепортируется в воду за игроком, стоящим в воде.
     */
    @SubscribeEvent
    public void onEndermanTeleport(EnderEntity event) {
        if (!(event.getEntity() instanceof Enderman)) {
            return;
        }
        if (!BalanceConfig.bool("block_cheese", "enderman_water_avoid")) {
            return;
        }
        LivingEntity target = ((Enderman) event.getEntity()).getTarget();
        if (!(target instanceof Player player)) {
            return;
        }
        if (!player.isInWater()) {
            return;
        }
        BlockPos dest = BlockPos.containing(event.getTargetX(), event.getTargetY(), event.getTargetZ());
        if (event.getTargetLevel().getFluidState(dest).is(FluidTags.WATER)) {
            event.setCanceled(true);
        }
    }

    /** Ищет Y поверхности в точке (x,z), чтобы отступление шло по земле. */
    private static double groundY(Level level, double x, double z, int fromY) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        for (int y = fromY + 6; y >= fromY - 8; y--) {
            BlockPos pos = new BlockPos(bx, y, bz);
            BlockPos above = new BlockPos(bx, y + 1, bz);
            BlockState state = level.getBlockState(pos);
            BlockState stateAbove = level.getBlockState(above);
            if (!state.getCollisionShape(level, pos).isEmpty()
                    && stateAbove.getCollisionShape(level, above).isEmpty()) {
                return y + 1;
            }
        }
        return fromY;
    }
}
