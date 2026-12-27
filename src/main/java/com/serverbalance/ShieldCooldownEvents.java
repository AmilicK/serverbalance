package com.serverbalance;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Кулдаун щита после отжатия: показывает, сколько тиков ещё нельзя поднять щит.
 * По умолчанию 100 тиков = 5 секунд (настройка shield.cooldown_ticks).
 */
public class ShieldCooldownEvents {

    private static final Map<UUID, Long> SHIELD_COOLDOWN = new HashMap<>();

    private static boolean isShield(ItemStack stack) {
        return stack.is(Items.SHIELD);
    }

    public static boolean isOnCooldown(Player player) {
        Long until = SHIELD_COOLDOWN.get(player.getUUID());
        return until != null && player.level().getGameTime() < until;
    }

    public static int cooldownLeft(Player player) {
        Long until = SHIELD_COOLDOWN.get(player.getUUID());
        if (until == null) {
            return 0;
        }
        long left = until - player.level().getGameTime();
        return left > 0 ? (int) left : 0;
    }

    /** Вызвать при отпускании ПКМ (щит убран). */
    private static void startCooldown(LivingEntity entity, ItemStack usedItem) {
        if (!(entity instanceof ServerPlayer player) || !isShield(usedItem)) {
            return;
        }
        int ticks = BalanceConfig.integer("shield", "cooldown_ticks");
        if (ticks <= 0) {
            return;
        }
        SHIELD_COOLDOWN.put(player.getUUID(), player.level().getGameTime() + ticks);
    }

    @SubscribeEvent
    public void onUseItemStop(LivingEntityUseItemEvent.Stop event) {
        startCooldown(event.getEntity(), event.getItem());
    }

    /** Не дать поднять щит, пока действует кулдаун. */
    @SubscribeEvent
    public void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (!BalanceConfig.bool("shield", "enabled")) {
            return;
        }
        Player player = event.getEntity();
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        if (event.getLevel().isClientSide()) {
            return;
        }
        if (!isShield(event.getItemStack())) {
            return;
        }
        if (!isOnCooldown(serverPlayer)) {
            return;
        }
        int left = cooldownLeft(serverPlayer);
        event.setCanceled(true);
        event.setCancellationResult(net.minecraft.world.InteractionResult.FAIL);
        if (serverPlayer.level().getGameTime() % 20L == 0L) {
            serverPlayer.sendOverlayMessage(Component.translatable(
                    "bal.shield.cooldown", (left + 19) / 20)
                    .withStyle(ChatFormatting.RED));
        }
    }

    @SubscribeEvent
    public void onPlayerTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (player.level().isClientSide()) {
            return;
        }
        // Clean up expired entries to keep the map small.
        SHIELD_COOLDOWN.entrySet().removeIf(entry -> player.level().getGameTime() >= entry.getValue());
    }
}
