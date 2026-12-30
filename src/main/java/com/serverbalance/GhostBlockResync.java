package com.serverbalance;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;

/**
 * Модуль ghost_block_resync — принудительная синхронизация блоков после отмены ломания.
 * <p>
 * Баг: при быстром копании (высокая эффективность, маяк) клиент иногда считает блок
 * сломанным, а сервер отменяет ломание — игрок застревает в невидимом блоке и его
 * откидывает назад («призрачный блок»).
 * <p>
 * Когда сервер отменяет ломание (BreakBlockEvent canceled), шлёт игроку
 * ClientboundBlockUpdatePacket для точки ломания и соседних блоков — клиент получает
 * реальное состояние сервера и признаки призрака пропадают.
 */
public class GhostBlockResync {

    private static final int[][] NEIGHBORS = {
            {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}
    };

    private static boolean enabled() {
        return BalanceConfig.bool("ghost_block_resync", "enabled");
    }

    @SubscribeEvent(receiveCanceled = true)
    public void onBreakBlock(BreakBlockEvent event) {
        if (!enabled()) {
            return;
        }
        if (!event.isCanceled()) {
            // Дополнительно: рассинхронизация без отмены (клиент думал, что блок сломан)
            // можно детектировать через проверку состояния блока на клиенте, но здесь
            // реагируем только на отменённые события сервера.
            return;
        }
        LevelAccessor level = event.getLevel();
        if (!(level instanceof ServerLevel sl)) {
            return;
        }
        ServerPlayer breaker = event.getPlayer() instanceof ServerPlayer sp ? sp : null;
        MinecraftServer srv = sl.getServer();
        BlockPos pos = event.getPos();
        int radius = BalanceConfig.integer("ghost_block_resync", "radius_blocks");
        double radiusSq = (double) radius * radius;
        boolean notifyBreaker = BalanceConfig.bool("ghost_block_resync", "notify_breaker");
        boolean neighbors = BalanceConfig.bool("ghost_block_resync", "resync_neighbors");
        Vec3 posCenter = Vec3.atCenterOf(pos);

        for (ServerPlayer target : srv.getPlayerList().getPlayers()) {
            if (target.level() != sl) {
                continue;
            }
            if (breaker != null && target == breaker && !notifyBreaker) {
                continue;
            }
            if (target.position().distanceToSqr(posCenter) > radiusSq) {
                continue;
            }
            sendUpdate(sl, target, pos);
            if (neighbors) {
                for (int[] n : NEIGHBORS) {
                    BlockPos nb = pos.offset(n[0], n[1], n[2]);
                    if (sl.isLoaded(nb)) {
                        sendUpdate(sl, target, nb);
                    }
                }
            }
        }
    }

    private static void sendUpdate(ServerLevel level, ServerPlayer player, BlockPos pos) {
        player.connection.send(new ClientboundBlockUpdatePacket(level, pos));
    }
}
