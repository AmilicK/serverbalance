package com.serverbalance;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;

/**
 * Спасение при падении в пустоту в Краю.
 * Вместо смерти игрок телепортируется на настройку end_void.rescue_y (по умолчанию 1488)
 * в Оверворлде на те же координаты X/Z. Если надеты элитры — они ломаются.
 */
public class EndVoidRescueEvents {

    @SubscribeEvent
    public void onDamage(LivingDamageEvent.Pre event) {
        LivingEntity entity = event.getEntity();
        if (!(entity instanceof ServerPlayer player)) {
            return;
        }
        if (player.level().isClientSide()) {
            return;
        }
        if (!BalanceConfig.bool("end_void", "enabled")) {
            return;
        }
        // Урон пустоты (падение в void).
        if (!event.getSource().is(DamageTypes.FELL_OUT_OF_WORLD)) {
            return;
        }
        // Только в Крае.
        Level level = player.level();
        if (!Level.END.equals(level.dimension())) {
            return;
        }

        event.setNewDamage(0.0f);

        // Телепорт в Оверворлде на заданную Y, те же X/Z.
        ServerLevel overworld = ((ServerLevel) player.level()).getServer().overworld();
        if (overworld == null) {
            return;
        }
        double x = player.getX();
        double z = player.getZ();
        double y = BalanceConfig.integer("end_void", "rescue_y");
        player.teleportTo(overworld, x, y, z,
                java.util.Set.of(), player.getYRot(), player.getXRot(), true);

        // Ломаем элитры, если надеты.
        ItemStack chest = player.getItemBySlot(EquipmentSlot.CHEST);
        if (chest.is(Items.ELYTRA)) {
            chest.hurtAndBreak(chest.getMaxDamage(), player.level(), player,
                    (stack) -> {});
            player.sendOverlayMessage(Component.translatable("bal.end_void.elytra_broken")
                    .withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
        }

        player.sendOverlayMessage(Component.translatable("bal.end_void.rescued")
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        ThreatState.onVoidEscape(player);
    }
}
