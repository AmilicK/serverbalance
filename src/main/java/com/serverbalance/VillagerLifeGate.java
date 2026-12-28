package com.serverbalance;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Модуль villager_routine — рутина жителя перед обновлением торгов и сменой профессии.
 *
 * <p>Торги обновляются только если за текущий день житель выполнил все условия из конфига:
 * поспал, поработал на станции, прошёл более walk_min_blocks блоков, пообщался с другим
 * жителем и увидел небо. Флаги сбрасываются в начале каждого нового дня.
 * Смена профессии разрешена только если за день был сон (profession_change_after_sleep).
 */
public final class VillagerLifeGate {

    private static final Map<UUID, VillagerData> STATES = new HashMap<>();

    public static VillagerData of(Villager villager) {
        return STATES.computeIfAbsent(villager.getUUID(), id -> new VillagerData());
    }

    /** Вызывается каждый тик для каждого жителя (из EntityTickEvent.Post). */
    public static void tick(Villager villager) {
        ServerLevel level = villager.level() instanceof ServerLevel sl ? sl : null;
        if (level == null) {
            return;
        }
        VillagerData st = of(villager);
        long day = level.getGameTime() / 24000L;
        if (st.day != day) {
            st.reset();
            st.day = day;
        }

        if (BalanceConfig.bool("villager_routine", "require_sleep") && villager.isSleeping()) {
            st.slept = true;
        }
        if (BalanceConfig.bool("villager_routine", "require_work")
                && villager.getBrain().getMemory(MemoryModuleType.LAST_WORKED_AT_POI).isPresent()) {
            st.worked = true;
        }
        if (BalanceConfig.bool("villager_routine", "require_walk")) {
            double d = villager.position().distanceToSqr(st.lastPos);
            st.walkDist += d;
            if (st.walkDist > walkThresholdSq()) {
                st.walked = true;
            }
        }
        st.lastPos = villager.position();

        if (BalanceConfig.bool("villager_routine", "require_social")
                && level.getEntitiesOfClass(Villager.class,
                        villager.getBoundingBox().inflate(socialRadius())).size() > 1) {
            st.socialized = true;
        }
        if (BalanceConfig.bool("villager_routine", "require_sky")
                && level.canSeeSky(villager.blockPosition())) {
            st.sky = true;
        }
    }

    /** Торги можно обновить, если все включённые условия выполнены. */
    public static boolean canRestock(Villager villager) {
        if (!BalanceConfig.bool("villager_routine", "enabled")) {
            return true;
        }
        VillagerData st = STATES.get(villager.getUUID());
        if (st == null) {
            return false;
        }
        if (BalanceConfig.bool("villager_routine", "require_sleep") && !st.slept) {
            return false;
        }
        if (BalanceConfig.bool("villager_routine", "require_work") && !st.worked) {
            return false;
        }
        if (BalanceConfig.bool("villager_routine", "require_walk") && !st.walked) {
            return false;
        }
        if (BalanceConfig.bool("villager_routine", "require_social") && !st.socialized) {
            return false;
        }
        if (BalanceConfig.bool("villager_routine", "require_sky") && !st.sky) {
            return false;
        }
        return true;
    }

    /** Смена профессии разрешена только после сна (если включено в конфиге). */
    public static boolean canChangeProfession(Villager villager) {
        if (!BalanceConfig.bool("villager_routine", "enabled")) {
            return true;
        }
        if (!BalanceConfig.bool("villager_routine", "profession_change_after_sleep")) {
            return true;
        }
        VillagerData st = STATES.get(villager.getUUID());
        return st != null && st.slept;
    }

    /** Сообщить игроку, чего не хватает жителю для рестока. */
    public static Component missingReason(Villager villager, ServerPlayer player) {
        VillagerData st = STATES.get(villager.getUUID());
        if (st == null) {
            return Component.translatable("bal.villager.not_ready").withStyle(ChatFormatting.RED);
        }
        StringBuilder missing = new StringBuilder();
        if (BalanceConfig.bool("villager_routine", "require_sleep") && !st.slept) {
            missing.append(Component.translatable("bal.villager.need_sleep").getString()).append("; ");
        }
        if (BalanceConfig.bool("villager_routine", "require_work") && !st.worked) {
            missing.append(Component.translatable("bal.villager.need_work").getString()).append("; ");
        }
        if (BalanceConfig.bool("villager_routine", "require_walk") && !st.walked) {
            missing.append(Component.translatable("bal.villager.need_walk").getString()).append("; ");
        }
        if (BalanceConfig.bool("villager_routine", "require_social") && !st.socialized) {
            missing.append(Component.translatable("bal.villager.need_social").getString()).append("; ");
        }
        if (BalanceConfig.bool("villager_routine", "require_sky") && !st.sky) {
            missing.append(Component.translatable("bal.villager.need_sky").getString()).append("; ");
        }
        if (missing.isEmpty()) {
            return null;
        }
        return Component.translatable("bal.villager.restock_blocked", missing.toString())
                .withStyle(ChatFormatting.RED);
    }

    private static double walkThresholdSq() {
        double b = BalanceConfig.dbl("villager_routine", "walk_min_blocks");
        return b * b;
    }

    private static int socialRadius() {
        return BalanceConfig.integer("villager_routine", "social_radius");
    }

    public static final class VillagerData {
        long day;
        boolean slept;
        boolean worked;
        boolean walked;
        boolean socialized;
        boolean sky;
        net.minecraft.world.phys.Vec3 lastPos = net.minecraft.world.phys.Vec3.ZERO;
        double walkDist;

        void reset() {
            slept = false;
            worked = false;
            walked = false;
            socialized = false;
            sky = false;
            walkDist = 0.0;
            lastPos = net.minecraft.world.phys.Vec3.ZERO;
        }
    }

    @SubscribeEvent
    public void onEntityTick(EntityTickEvent.Post event) {
        Entity entity = event.getEntity();
        if (entity instanceof Villager villager) {
            tick(villager);
        }
    }
}
