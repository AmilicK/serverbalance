package com.serverbalance;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gamerules.GameRules;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;

/**
 * Смерть игрока -> вместо выпадения вещей появляется гробница (GraveEntity).
 * Ломание гробницы -> всё содержимое в инвентарь ломающего.
 * Гробница неуязвима к урону от мобов; при смерти от любого источника — содержимое вываливается.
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

        // Сначала создаём гробницу, отменяем дроп только после успеха
        GraveEntity grave = new GraveEntity(((EntityType<GraveEntity>) ServerBalance.GRAVE.get()), level);
        grave.setPos(player.getX(), player.getY(), player.getZ());
        grave.setOwner(player.getUUID());
        grave.setOwnerName(player.getScoreboardName());
        grave.setCustomName(Component.literal(player.getScoreboardName()));
        grave.setCustomNameVisible(true);
        grave.setGlowingTag(true);
        stacks.forEach(grave::addItem);
        grave.setLifetime(BalanceConfig.integer("grave", "lifetime_ticks"));

        boolean added = level.addFreshEntity(grave);
        if (!added) {
            // Не удалось создать гробницу — не отменяем стандартный дроп
            ServerBalance.LOGGER.warn("grave: failed to spawn grave for {}, standard drops will apply", player.getScoreboardName());
            return;
        }

        event.setCanceled(true);

        player.sendOverlayMessage(Component.translatable("bal.grave.created")
                .withStyle(ChatFormatting.GOLD));
    }

    @SubscribeEvent
    public void onAttack(AttackEntityEvent event) {
        Entity target = event.getTarget();
        if (!(target instanceof GraveEntity grave)) {
            return;
        }
        // Выдача вещей, discard и сообщение — только на логическом сервере.
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide()) {
            return;
        }

        event.setCanceled(true); // урона нет — вместо него отдаём вещи

        List<ItemStack> items = grave.takeAll();
        for (ItemStack stack : items) {
            if (stack.isEmpty()) {
                continue;
            }
            if (!player.addItem(stack)) {
                // Полный инвентарь: выбрасываем непустой остаток рядом с игроком.
                levelSpawnDrop(player.level(), player.getX(), player.getY(), player.getZ(), stack);
            }
        }

        grave.discard();

        player.sendOverlayMessage(Component.translatable("bal.grave.taken", grave.getOwnerName())
                .withStyle(ChatFormatting.GREEN));
    }

    /** Гробница не получает урон от мобов, взрывов и прочего — только от игрока. */
    @SubscribeEvent
    public void onDamage(LivingDamageEvent.Pre event) {
        if (!(event.getEntity() instanceof GraveEntity)) {
            return;
        }
        DamageSource source = event.getSource();
        if (source.getEntity() instanceof Player) {
            return; // игрок может ломать
        }
        event.setNewDamage(0.0f);
    }

    /** При смерти гробницы (взрыв, пустота, устаревание) — содержимое вываливается. */
    @SubscribeEvent
    public void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof GraveEntity grave)) {
            return;
        }
        grave.spillContents();
    }

    private static void levelSpawnDrop(Level level, double x, double y, double z, ItemStack stack) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        serverLevel.addFreshEntity(new ItemEntity(serverLevel, x, y, z, stack));
    }
}
