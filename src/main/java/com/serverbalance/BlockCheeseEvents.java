package com.serverbalance;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Модуль block_cheese — «выкопал яму 3×1 и сиди в безопасности».
 * Если игрок бьёт опасного моба с возвышенности (выше моба на height_diff блоков)
 * или через узкий зазор (линия игрок→моб перекрыта блоками, удара достигает только через щель),
 * моб не стоит и не терпит удары, а сбрасывает цель и отступает от игрока за пределы досягаемости.
 */
public class BlockCheeseEvents {

    private static final class Retreat {
        long until;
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
            startRetreat(mob);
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
        return player.getY() - mob.getY() >= BalanceConfig.dbl("block_cheese", "height_diff");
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

    private static void startRetreat(Mob mob) {
        long now = mob.level().getGameTime();
        Retreat r = RETREATS.computeIfAbsent(mob.getUUID(), k -> new Retreat());
        long until = now + BalanceConfig.integer("block_cheese", "retreat_ticks");
        if (until > r.until) {
            r.until = until;
        }
        r.nextPathAt = 0L;
        mob.setTarget(null);
    }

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
        Retreat r = RETREATS.get(mob.getUUID());
        if (r == null) {
            return;
        }
        long now = mob.level().getGameTime();
        if (now >= r.until) {
            RETREATS.remove(mob.getUUID());
            return;
        }
        if (mob.getTarget() != null) {
            mob.setTarget(null);
        }
        if (now < r.nextPathAt) {
            return;
        }
        r.nextPathAt = now + 10L;

        Player threat = mob.level().getNearestPlayer(mob, 24.0);
        if (threat == null) {
            RETREATS.remove(mob.getUUID());
            return;
        }
        double dx = mob.getX() - threat.getX();
        double dz = mob.getZ() - threat.getZ();
        double len = Math.hypot(dx, dz);
        if (len < 0.1) {
            double a = mob.getRandom().nextDouble() * Math.PI * 2.0;
            dx = Math.cos(a);
            dz = Math.sin(a);
            len = 1.0;
        }
        double dist = BalanceConfig.dbl("block_cheese", "retreat_distance");
        double tx = mob.getX() + dx / len * dist;
        double tz = mob.getZ() + dz / len * dist;
        double ty = groundY(mob.level(), tx, tz, mob.getBlockY());
        mob.getNavigation().moveTo(tx, ty, tz, BalanceConfig.dbl("block_cheese", "retreat_speed"));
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
