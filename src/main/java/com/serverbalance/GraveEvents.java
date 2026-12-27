package com.serverbalance;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.gamerules.GameRules;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;

/**
 * Смерть игрока -> вместо выпадения вещей появляется гробница (GraveEntity).
 * Ломание гробницы -> всё содержимое в инвентарь ломающего.
 */
public class GraveEvents {

    @SubscribeEvent
    public void onLivingDrops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (!BalanceConfig.bool("grave", "enabled")) {
            return;
        }
        ServerLevel level = player.level();
        if (level.getGameRules().get(GameRules.KEEP_INVENTORY)) {
            return; // игрок и так сохраняет вещи — гробница не нужна
        }

        List<ItemStack> stacks = new ArrayList<>();
        for (ItemEntity drop : event.getDrops()) {
            stacks.add(drop.getItem());
        }
        if (stacks.isEmpty()) {
            return;
        }

        event.setCanceled(true);

        GraveEntity grave = new GraveEntity(((EntityType<GraveEntity>) ServerBalance.GRAVE.get()), level);
        grave.setPos(player.getX(), player.getY(), player.getZ());
        grave.setOwner(player.getUUID());
        grave.setOwnerName(player.getScoreboardName());
        grave.setCustomName(Component.literal(player.getScoreboardName()));
        grave.setCustomNameVisible(true);
        grave.setGlowingTag(true);
        stacks.forEach(grave::addItem);
        grave.setLifetime(BalanceConfig.integer("grave", "lifetime_ticks"));

        level.addFreshEntity(grave);

        player.sendOverlayMessage(Component.translatable("bal.grave.created")
                .withStyle(ChatFormatting.GOLD));
    }

    @SubscribeEvent
    public void onAttack(AttackEntityEvent event) {
        Entity target = event.getTarget();
        if (!(target instanceof GraveEntity grave)) {
            return;
        }
        Player player = (Player) event.getEntity();

        event.setCanceled(true); // наносим урон только nosotros — отдаём вещи

        List<ItemStack> items = grave.takeAll();
        for (ItemStack stack : items) {
            if (!player.addItem(stack)) {
                levelSpawnDrop(player.level(), player.getX(), player.getY(), player.getZ(), stack);
            }
        }

        grave.discard();

        player.sendOverlayMessage(Component.translatable("bal.grave.taken", grave.getOwnerName())
                .withStyle(ChatFormatting.GREEN));
    }

    private static void levelSpawnDrop(net.minecraft.world.level.Level level, double x, double y, double z, ItemStack stack) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        serverLevel.addFreshEntity(new ItemEntity(serverLevel, x, y, z, stack));
    }
}
