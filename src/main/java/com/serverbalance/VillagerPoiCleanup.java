package com.serverbalance;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Модуль villager_poi_cleanup — очистка зависших привязок жителей.
 * <p>
 * Баг: при перевозке жителя в другую деревню или через портал он часто «держит»
 * старую кровать или стол в памяти (Brain HOME / JOB_SITE), из-за чего перестаёт
 * обновлять торги и всю ночь топчется у чужой двери.
 * <p>
 * Раз в интервал конфига проверяет у каждого жителя память HOME и JOB_SITE:
 * если точка в другом измерении, или дальше radius_blocks блоков и до неё нет
 * пути — память стирается, и житель ищет новую кровать/станцию.
 */
public class VillagerPoiCleanup {

    private static boolean enabled() {
        return BalanceConfig.bool("villager_poi_cleanup", "enabled");
    }

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (!enabled()) {
            return;
        }
        if (server.getTickCount() % BalanceConfig.integer("villager_poi_cleanup", "interval_ticks") != 0) {
            return;
        }
        int radius = BalanceConfig.integer("villager_poi_cleanup", "radius_blocks");
        double radiusSq = (double) radius * radius;
        boolean clearHome = BalanceConfig.bool("villager_poi_cleanup", "clear_home");
        boolean clearJob = BalanceConfig.bool("villager_poi_cleanup", "clear_job");

        for (ServerLevel level : server.getAllLevels()) {
            // Используем прямой перебор загруженных сущностей без огромного AABB
            var villagers = level.getEntities(
                    EntityTypeTest.forClass(Villager.class),
                    e -> e.isAlive()
            );
            for (Villager villager : villagers) {
                Brain<?> brain = villager.getBrain();
                if (clearHome) {
                    checkPoi(brain, villager, level, MemoryModuleType.HOME, radiusSq);
                }
                if (clearJob) {
                    checkPoi(brain, villager, level, MemoryModuleType.JOB_SITE, radiusSq);
                }
            }
        }
    }

    private static void checkPoi(Brain<?> brain, Villager villager, ServerLevel level,
                                 MemoryModuleType<GlobalPos> type, double radiusSq) {
        var mem = brain.getMemory(type);
        if (mem.isEmpty()) {
            return;
        }
        GlobalPos gp = mem.get();
        if (!gp.dimension().equals(level.dimension())) {
            // Точка в другом измерении — привязка мёртва.
            // ВАЖНО: сначала releasePoi (ванильный Villager.releasePoi сам читает
            // адрес из памяти), и только затем стираем память — иначе освобождать
            // будет нечего и POI останется занятым навсегда.
            villager.releasePoi(type);
            brain.eraseMemory(type);
            return;
        }
        if (Vec3.atCenterOf(gp.pos()).distanceToSqr(villager.position()) <= radiusSq) {
            return; // рядом — всё в порядке
        }
        PathNavigation nav = villager.getNavigation();
        if (nav != null) {
            var path = nav.createPath(gp.pos(), 1);
            if (path != null && path.canReach()) {
                return; // путь есть и достижим — житель дойдёт сам
            }
        }
        villager.releasePoi(type);
        brain.eraseMemory(type);
    }
}
