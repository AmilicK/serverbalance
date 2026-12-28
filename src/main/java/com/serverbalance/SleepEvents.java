package com.serverbalance;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent;
import net.neoforged.neoforge.event.entity.player.PlayerWakeUpEvent;
import net.neoforged.neoforge.event.level.SleepFinishedTimeEvent;

/** Sleep restrictions: armor, cooldown between nights, daytime sleep, hunger cost on wake up. */
public class SleepEvents {

    private static final EquipmentSlot[] ARMOR_SLOTS = { EquipmentSlot.HEAD, EquipmentSlot.CHEST,
            EquipmentSlot.LEGS, EquipmentSlot.FEET };

    @SubscribeEvent
    public void onCanSleep(CanPlayerSleepEvent event) {
        if (!BalanceConfig.bool("sleep", "enabled")) {
            return;
        }
        ServerPlayer player = event.getEntity();
        Level level = player.level();

        // Allow sleeping during daytime when requested (only where beds normally require night).
        if (BalanceConfig.bool("sleep", "allow_day") && Level.OVERWORLD.equals(level.dimension())
                && !level.isDarkOutside()) {
            Player.BedSleepingProblem problem = event.getProblem();
            if (problem != null && problem != Player.BedSleepingProblem.OTHER_PROBLEM
                    && problem != Player.BedSleepingProblem.TOO_FAR_AWAY
                    && problem != Player.BedSleepingProblem.OBSTRUCTED
                    && problem != Player.BedSleepingProblem.NOT_SAFE) {
                event.setProblem(null);
            }
        }

        String armorMode = BalanceConfig.str("sleep", "armor_mode");
        if (!armorMode.equals("off") && wearsForbiddenArmor(player, armorMode)) {
            event.setProblem(new Player.BedSleepingProblem(Component.translatable(
                    armorMode.equals("heavy") ? "bal.sleep.no_heavy_armor" : "bal.sleep.no_armor")
                    .withStyle(ChatFormatting.RED)));
            return;
        }

        int cooldownTicks = BalanceConfig.integer("sleep", "cooldown_ticks");
        if (cooldownTicks > 0) {
            long last = player.getData(ServerBalance.LAST_SLEEP_AT.get());
            long now = level.getGameTime();
            if (last != Long.MIN_VALUE && now - last < cooldownTicks) {
                long left = (cooldownTicks - (now - last)) / 20L;
                String time = (left / 60) + ":" + String.format("%02d", left % 60);
                event.setProblem(new Player.BedSleepingProblem(Component.translatable("bal.sleep.cooldown", time)
                        .withStyle(ChatFormatting.RED)));
            }
        }
    }

    private static boolean wearsForbiddenArmor(Player player, String mode) {
        for (EquipmentSlot slot : ARMOR_SLOTS) {
            ItemStack stack = player.getItemBySlot(slot);
            if (stack.isEmpty()) {
                continue;
            }
            if (mode.equals("any")) {
                return true;
            }
            Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
            String path = id == null ? "" : id.getPath();
            if (path.startsWith("netherite_") || path.startsWith("diamond_") || path.startsWith("iron_")
                    || path.startsWith("chainmail_")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Не пропускать время при сне днём: если allow_day включён и игрок спит
     * днём в Оверворлде — отменяем сдвиг времени (ClockAdjustment). Ночь по-прежнему
     * пропускается как обычно.
     */
    @SubscribeEvent
    public void onSleepFinishedTime(SleepFinishedTimeEvent event) {
        if (!BalanceConfig.bool("sleep", "enabled")
                || !BalanceConfig.bool("sleep", "allow_day")) {
            return;
        }
        Level level = event.getLevel() instanceof Level lvl ? lvl : null;
        if (level == null || !Level.OVERWORLD.equals(level.dimension())) {
            return;
        }
        if (!level.isDarkOutside()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onWakeUp(PlayerWakeUpEvent event) {
        if (!BalanceConfig.bool("sleep", "enabled") || event.wakeImmediately()) {
            return;
        }
        Player player = event.getEntity();
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        // Некачественный сон: время не прошло, счётчики фантомов и дней без сна не обнуляются.
        if (PoorSleepEvents.hasBadSleep(serverPlayer)) {
            PoorSleepEvents.handleBadWake(serverPlayer);
            return;
        }
        long now = player.level().getGameTime();
        player.setData(ServerBalance.LAST_SLEEP_AT.get(), now);

        int hungerCost = BalanceConfig.integer("sleep", "hunger_cost");
        if (hungerCost > 0) {
            var food = player.getFoodData();
            food.setFoodLevel(Math.max(0, food.getFoodLevel() - hungerCost));
        }
        double saturationCost = BalanceConfig.dbl("sleep", "saturation_cost");
        if (saturationCost > 0.0) {
            var food = player.getFoodData();
            food.setSaturation((float) Math.max(0.0, food.getSaturationLevel() - saturationCost));
        }
        if (hungerCost > 0 || saturationCost > 0.0) {
            player.sendOverlayMessage(Component.translatable("bal.sleep.hunger_cost", hungerCost)
                    .withStyle(ChatFormatting.YELLOW));
        }
    }
}
