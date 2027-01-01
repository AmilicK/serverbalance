package com.serverbalance;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

/**
 * Nether altitude hazard: above the configured Y the player may not build, is held
 * at a low HP (never killed by the zone) and gets nausea plus debuffs.
 */
public class NetherEvents {

    @SubscribeEvent
    public void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        ServerLevel level = player.level();
        if (level.isClientSide()) {
            return;
        }
        if (!BalanceConfig.bool("nether", "enabled") || !Level.NETHER.equals(level.dimension())) {
            return;
        }
        int height = BalanceConfig.integer("nether", "height");
        if (player.getY() < height) {
            return;
        }
        if (level.getGameTime() % 20L != 0L) {
            return;
        }
        int duration = BalanceConfig.integer("nether", "effect_refresh_ticks");
        if (!player.isCreative()) {
            player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, duration,
                    BalanceConfig.integer("nether", "weakness_amp"), true, true, true));
            player.addEffect(new MobEffectInstance(MobEffects.MINING_FATIGUE, duration,
                    BalanceConfig.integer("nether", "mining_fatigue_amp"), true, true, true));
        }
        if (BalanceConfig.bool("nether", "nausea_enabled") && !player.isCreative()) {
            player.addEffect(new MobEffectInstance(MobEffects.NAUSEA, duration,
                    BalanceConfig.integer("nether", "nausea_amp"), true, true, true));
        }
        // Instead of killing: clamp the player's HP (default 1). Set clamp_hp=0 to disable.
        int clampHp = BalanceConfig.integer("nether", "clamp_hp");
        if (clampHp > 0 && player.getHealth() > clampHp) {
            player.setHealth(clampHp);
        }
        double damage = BalanceConfig.dbl("nether", "damage_per_second");
        if (damage > 0.0) {
            player.hurtServer(level, player.damageSources().magic(), (float) damage);
        }
        if (level.getGameTime() % 100L == 0L) {
            player.sendOverlayMessage(Component.translatable("bal.nether.height_warn", (int) height)
                    .withStyle(ChatFormatting.RED));
        }
    }

    /** Forbid placing blocks at or above the hazard height in the Nether. */
    @SubscribeEvent
    public void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!BalanceConfig.bool("nether", "enabled") || !BalanceConfig.bool("nether", "no_build")) {
            return;
        }
        if (!(event.getEntity().level() instanceof ServerLevel level) || !Level.NETHER.equals(level.dimension())) {
            return;
        }
        if (!(event.getItemStack().getItem() instanceof BlockItem)) {
            return; // only building (block placement) is forbidden
        }
        int height = BalanceConfig.integer("nether", "height");
        BlockPos placePos = event.getPos().relative(event.getFace());
        if (placePos.getY() >= height) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
            if (event.getEntity() instanceof ServerPlayer player && level.getGameTime() % 20L == 0L) {
                player.sendOverlayMessage(Component.translatable("bal.nether.height_build", height)
                        .withStyle(ChatFormatting.RED));
            }
        }
    }

    /** Запрет зажигать порталы выше настроенной высоты в Аду. */
    @SubscribeEvent
    public void onPortalSpawn(BlockEvent.PortalSpawnEvent event) {
        if (!BalanceConfig.bool("nether", "enabled") || !BalanceConfig.bool("nether", "no_portals")) {
            return;
        }
        if (!(event.getLevel() instanceof ServerLevel level) || !Level.NETHER.equals(level.dimension())) {
            return;
        }
        int height = BalanceConfig.integer("nether", "height");
        if (event.getPos().getY() >= height) {
            event.setCanceled(true);
        }
    }
}