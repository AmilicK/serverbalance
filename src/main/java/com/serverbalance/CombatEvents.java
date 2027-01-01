package com.serverbalance;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;
import net.neoforged.neoforge.event.entity.living.LivingUseTotemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** Respawn sickness, death wear, totem sickness and shield mechanics. */
public class CombatEvents {

    @SubscribeEvent
    public void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        ServerPlayer respawnPlayer = event.getEntity();
        ServerBalance.PlayerState.of(respawnPlayer).lastRespawnAt = respawnPlayer.level().getGameTime();
        if (!BalanceConfig.bool("respawn", "enabled")) {
            return;
        }
        if (BalanceConfig.bool("respawn", "only_on_death") && event.isEndConquered()) {
            return;
        }
        ServerPlayer player = event.getEntity();
        var random = player.getRandom();
        double minHp = BalanceConfig.dbl("respawn", "min_hp");
        double maxHp = Math.max(minHp, BalanceConfig.dbl("respawn", "max_hp"));
        float hp = (float) (minHp + random.nextDouble() * (maxHp - minHp));
        player.setHealth((float) Math.max(1.0, Math.min(player.getMaxHealth(), hp)));

        int minFood = BalanceConfig.integer("respawn", "min_food");
        int maxFood = Math.max(minFood, BalanceConfig.integer("respawn", "max_food"));
        int food = minFood + random.nextInt(maxFood - minFood + 1);
        player.getFoodData().setFoodLevel(Math.max(0, Math.min(20, food)));
        player.getFoodData().setSaturation(0.0F);

        player.sendOverlayMessage(Component.translatable("bal.combat.respawn",
                Math.round(player.getHealth()), player.getFoodData().getFoodLevel())
                .withStyle(ChatFormatting.RED));
    }

    @SubscribeEvent
    public void onDeath(LivingDeathEvent event) {
        if (!BalanceConfig.bool("death_wear", "enabled") || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        double percent = BalanceConfig.dbl("death_wear", "percent");
        if (percent <= 0.0) {
            return;
        }
        ServerLevel level = player.level();

        // Броня изнашивается, но НЕ ломается: остаётся минимум 1 прочность.
        if (BalanceConfig.bool("death_wear", "armor")) {
            for (EquipmentSlot slot : new EquipmentSlot[] { EquipmentSlot.HEAD, EquipmentSlot.CHEST,
                    EquipmentSlot.LEGS, EquipmentSlot.FEET }) {
                damageOnDeath(player, level, player.getItemBySlot(slot), percent, false);
            }
        }
        if (BalanceConfig.bool("death_wear", "hotbar")) {
            var inventory = player.getInventory();
            for (int i = 0; i < 9; i++) {
                damageOnDeath(player, level, inventory.getItem(i), percent, true);
            }
        }
    }

    private static void damageOnDeath(ServerPlayer player, ServerLevel level, ItemStack stack, double percent,
            boolean canBreak) {
        if (stack.isEmpty() || !stack.isDamageableItem()) {
            return;
        }
        int damage = (int) Math.max(1.0, Math.round(stack.getMaxDamage() * percent / 100.0));
        int newDamage = stack.getDamageValue() + damage;
        if (newDamage >= stack.getMaxDamage()) {
            if (canBreak) {
                stack.shrink(1);
                level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ITEM_BREAK.value(),
                        SoundSource.PLAYERS, 0.8F, 1.0F);
            } else {
                // Не даём.break: оставляем минимум 1 единицу прочности.
                stack.setDamageValue(Math.max(0, stack.getMaxDamage() - 1));
            }
        } else {
            stack.setDamageValue(newDamage);
        }
    }

    @SubscribeEvent
    public void onUseTotem(LivingUseTotemEvent event) {
        if (!BalanceConfig.bool("totem", "enabled") || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        int cooldownTicks = BalanceConfig.integer("totem", "cooldown_ticks");
        if (cooldownTicks <= 0) {
            return;
        }
        long now = player.level().getGameTime();
        long readyAt = player.getData(ServerBalance.TOTEM_READY_AT.get());
        if (now < readyAt) {
            long left = (readyAt - now) / 20L;
            ServerBalance.PlayerState state = ServerBalance.PlayerState.of(player);
            state.pendingTotemDeath = true;
            ThreatState.onTotemBurn(player);
            player.sendOverlayMessage(Component.translatable("bal.combat.totem_burned",
                    (left / 60) + ":" + String.format("%02d", left % 60)).withStyle(ChatFormatting.DARK_RED));
        } else {
            player.setData(ServerBalance.TOTEM_READY_AT.get(), now + cooldownTicks);
            // Таймер болезни тотема показывается эффектом (иконка: тотем с красными глазами).
            if (!player.isCreative()) {
                player.addEffect(new MobEffectInstance(ServerBalance.TOTEM_SICKNESS,
                        cooldownTicks, 0, false, true, true));
            }
            player.sendOverlayMessage(Component.translatable("bal.combat.totem_saved",
                    cooldownTicks / 20 / 60).withStyle(ChatFormatting.GOLD));
        }
    }

    @SubscribeEvent
    public void onPlayerTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (player.level().isClientSide()) {
            return;
        }
        ServerBalance.PlayerState state = ServerBalance.PlayerState.of(player);

        // Totem used while on cooldown: vanilla already consumed the totem and saved the player for one
        // tick, now finish the job so the totem truly "burns without saving".
        if (state.pendingTotemDeath) {
            state.pendingTotemDeath = false;
            if (player instanceof ServerPlayer serverPlayer && player.isAlive()) {
                player.sendOverlayMessage(Component.translatable("bal.combat.totem_no_save")
                        .withStyle(ChatFormatting.DARK_RED));
                serverPlayer.kill(serverPlayer.level());
            }
        }

        // Track the moment a shield was raised for the parry window.
        boolean usingShield = player.isUsingItem() && player.getUseItem().is(Items.SHIELD);
        if (usingShield) {
            if (!state.shieldUsing) {
                state.shieldUsing = true;
                state.shieldRaiseTick = player.level().getGameTime();
            }
        } else {
            state.shieldUsing = false;
            state.shieldRaiseTick = -1L;
        }
    }

    @SubscribeEvent
    public void onShieldBlock(LivingShieldBlockEvent event) {
        if (!BalanceConfig.bool("shield", "enabled") || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (!event.getOriginalBlock() || event.getBlockedDamage() <= 0.0F) {
            return;
        }
        ItemStack useItem = player.getUseItem();
        if (!useItem.is(Items.SHIELD)) {
            return;
        }
        ServerBalance.PlayerState state = ServerBalance.PlayerState.of(player);
        long now = player.level().getGameTime();
        if (state.shieldRaiseTick < 0L && player.isUsingItem()) {
            state.shieldRaiseTick = now;
            state.shieldUsing = true;
        }
        long elapsed = state.shieldRaiseTick < 0L ? Long.MAX_VALUE : now - state.shieldRaiseTick;
        int parryWindow = BalanceConfig.integer("shield", "parry_window_ticks");
        double absorption;
        if (parryWindow > 0 && elapsed >= 0L && elapsed <= parryWindow) {
            absorption = BalanceConfig.dbl("shield", "parry_absorption");
        } else if (ServerBalance.hasCustomFlag(useItem, ServerBalance.TAG_UPGRADED_SHIELD)) {
            absorption = BalanceConfig.dbl("shield", "upgraded_absorption");
        } else {
            absorption = BalanceConfig.dbl("shield", "base_absorption");
        }
        float blocked = event.getOriginalBlockedDamage() * (float) Math.max(0.0, Math.min(1.0, absorption));
        event.setBlockedDamage(blocked);
    }
}
