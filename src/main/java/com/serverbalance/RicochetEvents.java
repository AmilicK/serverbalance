package com.serverbalance;

import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSources;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.ArrowLooseEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;

/**
 * Зачарование «Рикошет» на арбалет.
 * Стрела, попав в сущность, вылетает из неё в ближайшую сущность в радиусе
 * (уровень 1 — 5 блоков, 2 — 5.5, 3 — 6, 4 — 6.5, 5 — 7).
 * Количество рикошетов: 1/2/3/4/1. Урон каждой следующей цели на 10% меньше.
 * Эффекты зелий копируются на каждую цель с уменьшением длительности на 10%.
 * Несовместим с Пирсингом, Мултишотом и Быстрой зарядкой (тег crossbow).
 */
public class RicochetEvents {

    private static final String TAG_LEVEL = "sb_ricochet_lvl";
    private static final String TAG_REMAINING = "sb_ricochet_remaining";
    private static final String TAG_RADIUS = "sb_ricochet_radius";
    private static final String TAG_MAX = "sb_ricochet_max";

    private final Map<UUID, ArrayDeque<Integer>> queuedLevels = new ConcurrentHashMap<>();

    public RicochetEvents() {
    }

    @SubscribeEvent
    public void onArrowLoose(ArrowLooseEvent event) {
        if (!BalanceConfig.bool("ricochet", "enabled")) {
            return;
        }
        ItemStack bow = event.getBow();
        if (bow.isEmpty() || bow.getItem() != Items.CROSSBOW) {
            return;
        }
        Player player = event.getEntity();
        int level = enchantmentLevel(player.level(), bow);
        if (level <= 0) {
            return;
        }
        queuedLevels.computeIfAbsent(player.getUUID(), k -> new ArrayDeque<>()).addLast(level);
    }

    @SubscribeEvent
    public void onEntityJoin(EntityJoinLevelEvent event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof AbstractArrow arrow)) {
            return;
        }
        Entity source = arrow.getEffectSource();
        if (!(source instanceof Player player)) {
            return;
        }
        ArrayDeque<Integer> queue = queuedLevels.get(player.getUUID());
        if (queue == null || queue.isEmpty()) {
            return;
        }
        int level = queue.pollFirst();
        if (queue.isEmpty()) {
            queuedLevels.remove(player.getUUID());
        }
        CompoundTag tag = arrow.getPersistentData();
        tag.putInt(TAG_LEVEL, level);
        tag.putInt(TAG_MAX, ricochetCount(level));
        tag.putInt(TAG_REMAINING, ricochetCount(level));
        tag.putDouble(TAG_RADIUS, ricochetRadius(level));
    }

    @SuppressWarnings("unchecked")
    @SubscribeEvent
    public void onImpact(ProjectileImpactEvent event) {
        if (!BalanceConfig.bool("ricochet", "enabled")) {
            return;
        }
        Entity projectile = event.getProjectile();
        if (!(projectile instanceof AbstractArrow arrow)) {
            return;
        }
        CompoundTag tag = arrow.getPersistentData();
        if (!tag.contains(TAG_LEVEL)) {
            return;
        }
        int level = tag.getInt(TAG_LEVEL).orElse(0);
        int remaining = tag.getInt(TAG_REMAINING).orElse(0);
        if (remaining <= 0) {
            return;
        }
        HitResult ray = event.getRayTraceResult();
        if (ray.getType() != HitResult.Type.ENTITY) {
            return;
        }
        Entity hit = ((EntityHitResult) ray).getEntity();
        if (!(hit instanceof LivingEntity)) {
            return;
        }

        Level arrowLevel = arrow.level();
        if (!(arrowLevel instanceof ServerLevel sl)) {
            return;
        }

        double radius = tag.getDouble(TAG_RADIUS).orElse(5.0);
        double decay = 1.0 - BalanceConfig.dbl("ricochet", "damage_decay_pct") / 100.0;
        int max = tag.getInt(TAG_MAX).orElse(1);
        int bounce = max - (remaining - 1); // 1-based ricochet number

        AABB box = new AABB(arrow.getX() - radius, arrow.getY() - radius, arrow.getZ() - radius,
                arrow.getX() + radius, arrow.getY() + radius, arrow.getZ() + radius);
        List<LivingEntity> candidates = sl.getEntitiesOfClass(LivingEntity.class, box,
                e -> e != hit && e.isAlive());
        candidates.sort(Comparator.comparingDouble(e -> e.distanceToSqr(arrow)));
        LivingEntity next = candidates.isEmpty() ? null : candidates.get(0);
        if (next == null) {
            return;
        }

        tag.putInt(TAG_REMAINING, remaining - 1);

        double baseDamage = tag.getDouble("sb_ricochet_damage").orElse(0.0);
        if (baseDamage <= 0.0) {
            baseDamage = BalanceConfig.dbl("ricochet", "base_damage");
        }
        double damage = baseDamage * Math.pow(decay, bounce);

        Entity shooter = arrow.getEffectSource();
        next.hurtServer(sl, sl.damageSources().arrow(arrow, shooter), (float) damage);

        // tipped arrow effects spread to each target with 10% shorter duration per bounce
        ItemStack arrowItem = arrow.getWeaponItem();
        if (arrowItem != null && !arrowItem.isEmpty()) {
            PotionContents contents = arrowItem.get(DataComponents.POTION_CONTENTS);
            if (contents != null && contents.hasEffects()) {
                double durMult = Math.pow(decay, bounce);
                for (var eff : contents.getAllEffects()) {
                    int newDur = (int) (eff.getDuration() * durMult);
                    if (newDur > 0) {
                        next.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                                eff.getEffect(), newDur, eff.getAmplifier(), eff.isAmbient(), true));
                    }
                }
            }
        }

        arrow.playSound(SoundEvents.ARROW_HIT, 0.5f, 1.0f);
    }

    private static int enchantmentLevel(Level level, ItemStack stack) {
        if (level.isClientSide() || stack.isEmpty()) {
            return 0;
        }
        try {
            java.util.Optional<net.minecraft.core.Holder.Reference<net.minecraft.world.item.enchantment.Enchantment>> holder = level.registryAccess()
                    .lookupOrThrow(Registries.ENCHANTMENT)
                    .get(ResourceKey.create(Registries.ENCHANTMENT,
                            Identifier.fromNamespaceAndPath(ServerBalance.MODID, "ricochet")));
            if (holder.isEmpty()) {
                return 0;
            }
            return stack.getEnchantments().getLevel(holder.get());
        } catch (Exception ignored) {
            return 0;
        }
    }

    private static int ricochetCount(int level) {
        return switch (level) {
            case 2 -> 2;
            case 3 -> 3;
            case 4 -> 4;
            default -> 1;
        };
    }

    private static double ricochetRadius(int level) {
        return switch (level) {
            case 2 -> 5.5;
            case 3 -> 6.0;
            case 4 -> 6.5;
            default -> level >= 5 ? 7.0 : 5.0;
        };
    }
}
