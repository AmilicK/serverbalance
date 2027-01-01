package com.serverbalance;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractBedBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;

import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent;
import net.neoforged.neoforge.event.entity.player.PlayerWakeUpEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerRespawnEvent;
import net.neoforged.neoforge.event.level.SleepFinishedTimeEvent;

/**
 * Модуль poor_sleep — некачественный сон.
 *
 * <p>Кровать считается "плохой", если хотя бы один её блок:
 * <ul>
 *   <li>находится под открытым небом ({@link Level#canSeeSky});</li>
 *   <li>освещён слабее порога настройки light_threshold ({@link Level#getMaxLocalRawBrightness}).</li>
 * </p>
 *
 * <p>При засыпании на плохой кровати игрок получает уведомление, а сам сон не засчитывается:
 * время ночи не пропускается, счётчик времени с последнего сна (фантомы/дни без сна) не обнуляется.
 */
public class PoorSleepEvents {

    private static final Map<UUID, Integer> BAD_TIME_SINCE_REST = new ConcurrentHashMap<>();

    /** Порог света из конфига (poor_sleep.light_threshold, по умолчанию 7). */
    private static int minLight() {
        return BalanceConfig.integer("poor_sleep", "light_threshold");
    }

    public PoorSleepEvents() {
    }

    /** Вернуть положение второй половины кровати (головная/ножная часть). */
    private static BlockPos partner(Level level, BlockPos pos, BlockState state) {
        if (!(state.getBlock() instanceof BedBlock)) {
            return null;
        }
        if (!state.hasProperty(HorizontalDirectionalBlock.FACING) || !state.hasProperty(AbstractBedBlock.PART)) {
            return null;
        }
        Direction facing = state.getValue(HorizontalDirectionalBlock.FACING);
        BedPart part = state.getValue(AbstractBedBlock.PART);
        return part == BedPart.FOOT ? pos.relative(facing) : pos.relative(facing.getOpposite());
    }

    /** Плохая кровать: хоть один её блок под открытым небом или слишком темный. */
    private static boolean poorBed(Level level, BlockPos pos, BlockState state) {
        BlockPos first = pos;
        BlockPos second = partner(level, pos, state);
        if (second == null || second.equals(pos)) {
            second = null;
        }
        BlockPos[] blocks = second == null ? new BlockPos[] { pos } : new BlockPos[] { pos, second };
        for (BlockPos b : blocks) {
            if (!level.isLoaded(b)) {
                continue;
            }
            BlockState st = level.getBlockState(b);
            if (!(st.getBlock() instanceof AbstractBedBlock)) {
                continue;
            }
            if (level.canSeeSky(b)) {
                return true;
            }
            if (level.getMaxLocalRawBrightness(b) < minLight()) {
                return true;
            }
        }
        return false;
    }

    public static boolean hasBadSleep(Player player) {
        return BAD_TIME_SINCE_REST.containsKey(player.getUUID());
    }

    /** Восстановить счётчик времени без сна и очистить флаг (вызывается при пробуждении). */
    public static void handleBadWake(ServerPlayer player) {
        Integer captured = BAD_TIME_SINCE_REST.remove(player.getUUID());
        if (captured != null) {
            player.awardStat(Stats.CUSTOM.get(Stats.TIME_SINCE_REST), captured.intValue());
        }
    }

    @SubscribeEvent
    public void onCanSleep(CanPlayerSleepEvent event) {
        if (!BalanceConfig.bool("poor_sleep", "enabled")) {
            return;
        }
        ServerPlayer player = event.getEntity();
        Level level = player.level();
        BlockPos pos = event.getPos();
        BlockState state = event.getState();
        if (!(state.getBlock() instanceof BedBlock)) {
            return;
        }
        if (!poorBed(level, pos, state)) {
            // Попытка сна на хорошей кровати — прежняя «плохая» отметка сбрасывается,
            // иначе она пережила бы отказ и испортила следующий хороший сон.
            BAD_TIME_SINCE_REST.remove(player.getUUID());
            return;
        }

        BAD_TIME_SINCE_REST.put(player.getUUID(),
                player.getStats().getValue(Stats.CUSTOM.get(Stats.TIME_SINCE_REST)));
        player.sendOverlayMessage(Component.translatable("bal.sleep.poor_quality")
                .withStyle(ChatFormatting.YELLOW));
    }

    /** Ночь не пропускается, если хоть один спящий игрок лежит на плохой кровати. */
    @SubscribeEvent
    public void onSleepFinishedTime(SleepFinishedTimeEvent event) {
        if (!BalanceConfig.bool("poor_sleep", "enabled")) {
            return;
        }
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        for (ServerPlayer sp : level.getPlayers(p -> true)) {
            if (sp.isSleeping() && BAD_TIME_SINCE_REST.containsKey(sp.getUUID())) {
                event.setCanceled(true);
                return;
            }
        }
    }

    @SubscribeEvent
    public void onWakeUp(PlayerWakeUpEvent event) {
        if (!BalanceConfig.bool("poor_sleep", "enabled") || event.wakeImmediately()) {
            return;
        }
        Player player = event.getEntity();
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        handleBadWake(serverPlayer);
    }

    @SubscribeEvent
    public void onLogout(PlayerLoggedOutEvent event) {
        BAD_TIME_SINCE_REST.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public void onRespawn(PlayerRespawnEvent event) {
        BAD_TIME_SINCE_REST.remove(event.getEntity().getUUID());
    }
}
