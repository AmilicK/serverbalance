package com.serverbalance;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.network.chat.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Модуль chunk_spawn_limit: события.
 * <ul>
 *   <li>{@link LivingDeathEvent} — считает убийства мобов по чанкам и дням; при превышении
 *       лимита блокирует тип в чанке и соседних на 3 игровых дня.</li>
 *   <li>{@link FinalizeSpawnEvent} — отменяет спавн заблокированных типов в заблокированных чанках.</li>
 *   <li>{@link PlayerTickEvent.Post} / вход в мир — объявляет при входе в чанк с лимитом.</li>
 * </ul>
 */
public class ChunkSpawnLimitEvents {

    private final Map<UUID, ChunkPos> lastChunk = new ConcurrentHashMap<>();

    public ChunkSpawnLimitEvents() {
    }

    @SubscribeEvent
    public void onLivingDeath(LivingDeathEvent event) {
        if (!ChunkSpawnLimit.get().enabled()) {
            return;
        }
        var entity = event.getEntity();
        if (!(entity instanceof Mob)) {
            return;
        }
        if (entity.getType().getCategory() != MobCategory.MONSTER) {
            return;
        }
        if (entity.level().isClientSide()) {
            return;
        }
        ServerLevel level = (ServerLevel) entity.level();
        BlockPos ep = BlockPos.containing(entity.getX(), entity.getY(), entity.getZ());
        ChunkPos pos = new ChunkPos(ep.getX() >> 4, ep.getZ() >> 4);
        ChunkSpawnLimit.get().recordKill(level, pos, entity.getType());
    }

    @SubscribeEvent
    public void onFinalizeSpawn(FinalizeSpawnEvent event) {
        if (!ChunkSpawnLimit.get().enabled()) {
            return;
        }
        var mob = event.getEntity();
        if (mob.getType().getCategory() != MobCategory.MONSTER) {
            return;
        }
        if (mob.level().isClientSide()) {
            return;
        }
        ServerLevel level = (ServerLevel) mob.level();
        BlockPos mp = BlockPos.containing(mob.getX(), mob.getY(), mob.getZ());
        ChunkPos pos = new ChunkPos(mp.getX() >> 4, mp.getZ() >> 4);
        long currentDay = ChunkSpawnLimit.dayNum(level);
        if (ChunkSpawnLimit.get().isBlocked(level, pos, mob.getType(), currentDay)) {
            event.setSpawnCancelled(true);
        }
    }

    @SubscribeEvent
    public void onPlayerTickPost(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (player.level().isClientSide()) {
            return;
        }
        ServerLevel level = (ServerLevel) player.level();
        BlockPos pp = BlockPos.containing(player.getX(), player.getY(), player.getZ());
        ChunkPos now = new ChunkPos(pp.getX() >> 4, pp.getZ() >> 4);
        ChunkPos prev = lastChunk.put(player.getUUID(), now);
        if (prev == null || !prev.equals(now)) {
            announceIfBlocked((ServerPlayer) player, level, now);
        }
    }

    @SubscribeEvent
    public void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        ServerPlayer player = event.getEntity();
        if (player.level().isClientSide()) {
            return;
        }
        BlockPos pp = BlockPos.containing(player.getX(), player.getY(), player.getZ());
        lastChunk.put(player.getUUID(), new ChunkPos(pp.getX() >> 4, pp.getZ() >> 4));
        announceIfBlocked(player, (ServerLevel) player.level(), new ChunkPos(pp.getX() >> 4, pp.getZ() >> 4));
    }

    @SubscribeEvent
    public void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        lastChunk.remove(event.getEntity().getUUID());
    }

    private static void announceIfBlocked(ServerPlayer player, ServerLevel level, ChunkPos pos) {
        long currentDay = ChunkSpawnLimit.dayNum(level);
        var names = ChunkSpawnLimit.get().blockedTypes(level, pos, currentDay);
        if (names.isEmpty()) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (Component c : names) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(c.getString());
        }
        Component msg = Component.literal("Достигнут лимит спавна в этом чанке: " + sb.toString());
        player.sendSystemMessage(msg);
    }


}
