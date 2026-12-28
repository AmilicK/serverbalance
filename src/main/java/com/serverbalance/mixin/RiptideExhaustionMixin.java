package com.serverbalance.mixin;

import com.serverbalance.BalanceConfig;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Модуль riptide_exhaustion: рывок трезубца счаром Тягун тратит сытость и
 * накладывает короткую паузу перед следующим рывком (как усталость элитр).
 * Редиректит Player.push(...) в TridentItem.releaseUsing — именно там ванила
 * применяет импульс рывка. Если на игроке aktifен кулдаун, рывок отменяется.
 */
@Mixin(net.minecraft.world.item.TridentItem.class)
public class RiptideExhaustionMixin {

    private static final String TAG_COOLDOWN = "sb_riptide_cooldown";

    @Redirect(
            method = "releaseUsing",
            at = @At(value = "INVOKE",
                    target = "net/minecraft/world/entity/player/Player.push(DDD)V"))
    private void sb$redirectRiptidePush(Player player, double x, double y, double z) {
        if (!BalanceConfig.bool("riptide_exhaustion", "enabled")) {
            player.push(x, y, z);
            return;
        }

        CompoundTag tag = player.getPersistentData();
        int cooldown = tag.getInt(TAG_COOLDOWN).orElse(0);
        if (cooldown > 0) {
            // На кулдауне — рывок отменяется (трезубец не улетает, импульс не применяется).
            return;
        }

        // Тратим истощение голода (как при SprintJump/элитрах).
        float cost = (float) BalanceConfig.dbl("riptide_exhaustion", "hunger_cost");
        if (cost > 0.0f) {
            player.getFoodData().addExhaustion(cost);
        }

        // Устанавливаем кулдаун.
        int ticks = BalanceConfig.integer("riptide_exhaustion", "cooldown_ticks");
        tag.putInt(TAG_COOLDOWN, ticks);

        player.push(x, y, z);
    }
}
