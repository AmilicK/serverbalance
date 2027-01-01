package com.serverbalance;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity.RemovalReason;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.SpectralArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.player.ArrowLooseEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Зачарование «Рикошет» на арбалет.
 * Стрела исчезает при первом попадании без дропа, урон наносится сразу.
 * Оставшиеся отскоки наносятся следующим целям через задержку {@value #DELAY} тиков.
 * Количество отскоков равно уровню зачарования (1..5); радиус 5 / 5,5 / 6 / 6,5 / 7 блоков.
 */
public final class RicochetEvents {
    private static final ResourceKey<Enchantment> RICOCHET = ResourceKey.create(Registries.ENCHANTMENT,
            Identifier.fromNamespaceAndPath(ServerBalance.MODID, "ricochet"));

    static final int DELAY = 5;
    private static final int MAX_FLIGHT_TICKS = 120;
    private static final int MAX_HISTORY = 16;

    private static class ArrowState {
        ServerLevel level;
        int rank;            // уровень зачарования
        int hits;            // число уже применённых ударов этой стрелой (включая первое)
        UUID previous;       // цель последнего удара
        long lastHit;        // тик последнего удара
        Vec3 pos;            // точка последнего попадания — центр следующего выбора
        AbstractArrow arrowRef; // ссылка на стрелу (может быть уже удалена после первого попадания)
        int remaining;       // осталось отскоков после текущего удара
        double damage;       // урон следующего отскока
        long strikeAt;       // тик применения следующего отскока
        long hopUntil;       // тик forced-удаления зависшей стрелы/отложенного удара
    }

    private final ConcurrentHashMap<UUID, ArrowState> arrows = new ConcurrentHashMap<>();
    /** Очередь уровней зачарования на игрока: выстрел -> появление стрелы в мире. */
    private final ConcurrentHashMap<UUID, ArrayDeque<Integer>> queuedLevels = new ConcurrentHashMap<>();

    @SubscribeEvent
    public void onArrowLoose(ArrowLooseEvent event) {
        if (!BalanceConfig.bool("ricochet", "enabled")) {
            return;
        }
        ItemStack bow = event.getBow();
        if (bow.isEmpty() || bow.getItem() != Items.CROSSBOW) {
            return;
        }
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        int rank = enchantmentLevel(player.level(), bow);
        if (rank <= 0 || rank > 5) {
            return;
        }
        queuedLevels.computeIfAbsent(player.getUUID(), k -> new ArrayDeque<>()).addLast(rank);
    }

    @SubscribeEvent
    public void onEntityJoin(EntityJoinLevelEvent event) {
        if (!BalanceConfig.bool("ricochet", "enabled")) {
            return;
        }
        var entity = event.getEntity();
        if (!(entity instanceof AbstractArrow arrow)) {
            return;
        }
        if (arrow.level().isClientSide()) {
            return;
        }
        var source = arrow.getEffectSource();
        if (!(source instanceof Player player)) {
            return;
        }
        ArrayDeque<Integer> queue = queuedLevels.get(player.getUUID());
        if (queue == null || queue.isEmpty()) {
            return;
        }
        int rank = queue.pollFirst();
        if (queue.isEmpty()) {
            queuedLevels.remove(player.getUUID());
        }
        CompoundTag tag = arrow.getPersistentData();
        ServerLevel level = (ServerLevel) arrow.level();
        tag.putInt("sb_ricochet_lvl", rank);
        tag.putInt("sb_ricochet_remaining", rank);
        tag.putDouble("sb_ricochet_damage", BalanceConfig.dbl("ricochet", "base_damage"));
        tag.putString("sb_ricochet_history", "");
        arrows.computeIfAbsent(arrow.getUUID(), k -> new ArrowState());
        ArrowState state = arrows.get(arrow.getUUID());
        state.level = level;
        state.rank = rank;
        state.remaining = rank;
        state.damage = BalanceConfig.dbl("ricochet", "base_damage");
        state.hopUntil = level.getGameTime() + MAX_FLIGHT_TICKS;
        state.arrowRef = arrow;
    }

    @SubscribeEvent
    public void onImpact(ProjectileImpactEvent event) {
        if (!BalanceConfig.bool("ricochet", "enabled")) {
            return;
        }
        if (!(event.getProjectile() instanceof AbstractArrow arrow) || arrow.isRemoved()) {
            return;
        }
        CompoundTag tag = arrow.getPersistentData();
        if (!tag.contains("sb_ricochet_lvl")) {
            return;
        }
        if (!(event.getRayTraceResult() instanceof EntityHitResult hit)) {
            return;
        }
        LivingEntity target = hit.getEntity() instanceof LivingEntity living ? living : null;
        if (target == null || target instanceof Enderman) {
            event.setCanceled(true);
            return;
        }
        if (!(arrow.getOwner() instanceof Player shooter)) {
            return;
        }
        if (!(arrow.level() instanceof ServerLevel level)) {
            return;
        }
        ItemStack weapon = arrow.getWeaponItem();
        if (weapon == null || !weapon.is(Items.CROSSBOW)) {
            return;
        }

        long now = level.getGameTime();
        ArrowState state = arrows.computeIfAbsent(arrow.getUUID(), k -> new ArrowState());
        state.level = level;
        state.hopUntil = now + MAX_FLIGHT_TICKS;
        state.arrowRef = arrow;

        // Стрела исчезает при первом попадании — отменяем ванильный хит и дроп.
        event.setCanceled(true);

        // Задержка между отскоками: стрела исчезла уже, отложенный удар срабатывает по таймеру.
        if (now < state.lastHit + DELAY && state.hits > 0) {
            return;
        }

        double damage = tag.getDouble("sb_ricochet_damage").orElse(BalanceConfig.dbl("ricochet", "base_damage"));
        boolean hitApplied = false;
        if (damage > 0.0) {
            hitApplied = target.hurtServer(level, level.damageSources().arrow(arrow, shooter), (float) damage);
        }

        if (hitApplied) {
            recordHit(tag, target.getUUID());
            state.previous = target.getUUID();
            applyPotionEffects(arrow, shooter, target, state.hits, state.rank);
            if (arrow instanceof SpectralArrow) {
                double scale = effectScale(state.hits, state.rank);
                target.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                        net.minecraft.world.effect.MobEffects.GLOWING,
                        Math.max(1, (int) (200.0 * scale)), 0), shooter);
            }
        }

        level.playSound(null, target.getX(), target.getY(), target.getZ(),
                SoundEvents.ARROW_HIT, SoundSource.PLAYERS, 0.5F, 1.2F);
        level.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY(), target.getZ(), 8, 0.3D, 0.3D, 0.3D, 0.1D);
        state.pos = target.getBoundingBox().getCenter();
        state.lastHit = now;
        boolean firstHit = state.hits == 0;
        state.hits++;

        int hitsLeft = tag.getInt("sb_ricochet_remaining").orElse(0) - 1;
        tag.putInt("sb_ricochet_remaining", hitsLeft);
        double decay = 1.0 - BalanceConfig.dbl("ricochet", "damage_decay_pct") / 100.0;
        tag.putDouble("sb_ricochet_damage", damage * decay);
        state.remaining = hitsLeft;
        state.damage = damage * decay;
        if (firstHit) {
            // Стрела исчезает при первом попадании без дропа; остальные удары — отложенные.
            arrow.remove(RemovalReason.KILLED);
            if (hitsLeft > 0) {
                state.strikeAt = now + DELAY;
            } else {
                arrows.remove(arrow.getUUID());
            }
            return;
        }

        if (hitsLeft <= 0 || !hitApplied) {
            arrows.remove(arrow.getUUID());
            return;
        }
        state.strikeAt = now + DELAY;
    }

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        if (arrows.isEmpty()) {
            return;
        }
        if (!BalanceConfig.bool("ricochet", "enabled")) {
            arrows.clear();
            return;
        }
        ServerLevel level = event.getServer().overworld();
        long now = level.getGameTime();
        java.util.Map<UUID, ArrowState> snapshot = new java.util.HashMap<>(arrows);
        for (var entry : snapshot.entrySet()) {
            UUID uuid = entry.getKey();
            ArrowState state = entry.getValue();
            if (now > state.hopUntil) {
                removeArrow(uuid, state);
                continue;
            }
            AbstractArrow liveArrow = null;
            if (state.strikeAt <= 0) {
                Object ent = level.getEntities().get(uuid);
                if (ent instanceof AbstractArrow a) liveArrow = a;
                if (liveArrow == null || liveArrow.isRemoved()) {
                    removeArrow(uuid, state);
                    continue;
                }
            }
            if (state.strikeAt > 0 && now >= state.strikeAt) {
                state.strikeAt = 0;
                strikeArrow(level, liveArrow != null ? liveArrow : state.arrowRef, state);
            }
        }
    }

    private void strikeArrow(ServerLevel level, AbstractArrow arrow, ArrowState state) {
        if (arrow == null) {
            arrow = state.arrowRef;
        }
        LivingEntity next = selectTarget(level, arrow, state);
        if (next == null) {
            removeArrow(arrow.getUUID(), state);
            return;
        }
        double damage = state.damage;
        boolean hitApplied = false;
        if (damage > 0.0) {
            hitApplied = next.hurtServer(level, level.damageSources().arrow(arrow,
                    arrow.getOwner() instanceof Player p ? p : null), (float) damage);
        }
        if (hitApplied) {
            drawRicochetTrail(level, state.pos, next.getBoundingBox().getCenter());
            CompoundTag tag = arrow.getPersistentData();
            recordHit(tag, next.getUUID());
            state.previous = next.getUUID();
            applyPotionEffects(arrow, null == arrow.getOwner() ? null : (Player) arrow.getOwner(), next,
                    state.hits, state.rank);
            if (arrow instanceof SpectralArrow) {
                double scale = effectScale(state.hits, state.rank);
                next.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                        net.minecraft.world.effect.MobEffects.GLOWING,
                        Math.max(1, (int) (200.0 * scale)), 0),
                        arrow.getOwner() instanceof Player p ? p : null);
            }
        }

        level.playSound(null, next.getX(), next.getY(), next.getZ(),
                SoundEvents.ARROW_HIT, SoundSource.PLAYERS, 0.5F, 1.2F);
        level.sendParticles(ParticleTypes.CRIT, next.getX(), next.getY(), next.getZ(), 8, 0.3D, 0.3D, 0.3D, 0.1D);
        state.pos = next.getBoundingBox().getCenter();
        state.lastHit = level.getGameTime();
        state.hits++;

        int hitsLeft = state.remaining - 1;
        state.remaining = hitsLeft;
        CompoundTag tag = arrow.getPersistentData();
        tag.putInt("sb_ricochet_remaining", hitsLeft);
        double decay = 1.0 - BalanceConfig.dbl("ricochet", "damage_decay_pct") / 100.0;
        state.damage = damage * decay;
        tag.putDouble("sb_ricochet_damage", state.damage);

        if (hitsLeft <= 0 || !hitApplied) {
            removeArrow(arrow.getUUID(), state);
            return;
        }
        state.strikeAt = level.getGameTime() + DELAY;
    }

    private static LivingEntity selectTarget(ServerLevel level, AbstractArrow arrow, ArrowState state) {
        double radius = 5.0 + (state.rank - 1) * 0.5;
        Vec3 from = state.pos == null ? arrow.position() : state.pos;
        AABB area = new AABB(from, from).inflate(radius);
        double radiusSq = radius * radius;
        CompoundTag tag = arrow.getPersistentData();
        String history = tag.getString("sb_ricochet_history").orElse("");
        List<LivingEntity> fresh = new ArrayList<>();
        List<LivingEntity> repeat = new ArrayList<>();
        RandomSource rng = level.getRandom();
        for (LivingEntity candidate : level.getEntitiesOfClass(LivingEntity.class, area)) {
            if (candidate == arrow.getOwner() || candidate.getUUID().equals(state.previous)
                    || candidate instanceof Enderman || candidate instanceof GraveEntity
                    || candidate.isSpectator() || !candidate.isAlive() || candidate.isRemoved()
                    || !candidate.canBeHitByProjectile()) {
                continue;
            }
            if (candidate instanceof Player player && (player.isCreative()
                    || !((Player) arrow.getOwner()).canHarmPlayer(player))) {
                continue;
            }
            Vec3 to = candidate.getBoundingBox().getCenter();
            if (from.distanceToSqr(to) > radiusSq) {
                continue;
            }
            if (level.clipIncludingBorder(new net.minecraft.world.level.ClipContext(from, to,
                    net.minecraft.world.level.ClipContext.Block.COLLIDER,
                    net.minecraft.world.level.ClipContext.Fluid.NONE, arrow)).getType() != HitResult.Type.MISS) {
                continue;
            }
            String id = candidate.getUUID().toString();
            boolean seen = history.isEmpty() ? false : ("," + history + ",").contains("," + id + ",");
            (seen ? repeat : fresh).add(candidate);
        }
        List<LivingEntity> pool;
        if (!fresh.isEmpty() && rng.nextDouble() < 0.7) {
            pool = fresh;
        } else if (!repeat.isEmpty()) {
            pool = repeat;
        } else {
            pool = fresh;
        }
        if (pool.isEmpty()) {
            return null;
        }
        pool.sort(Comparator.comparingDouble(e -> e.position().distanceToSqr(from)));
        return pool.get(0);
    }

    /** Draw only a confirmed hop; never show a path for a rejected hit. */
    private static void drawRicochetTrail(ServerLevel level, Vec3 from, Vec3 to) {
        if (from == null) {
            return;
        }
        int steps = Math.max(1, Math.min(64, (int) Math.ceil(from.distanceTo(to) / 0.25D)));
        for (int i = 0; i <= steps; i++) {
            Vec3 point = from.lerp(to, i / (double) steps);
            level.sendParticles(ParticleTypes.CRIT, point.x, point.y, point.z,
                    1, 0.015D, 0.015D, 0.015D, 0.0D);
        }
    }

    private static void recordHit(CompoundTag tag, UUID uuid) {
        String id = uuid.toString();
        String history = tag.getString("sb_ricochet_history").orElse("");
        String updated = history.isEmpty() ? id : history + "," + id;
        String[] all = updated.split(",");
        if (all.length > MAX_HISTORY) {
            StringBuilder sb = new StringBuilder();
            for (int i = all.length - MAX_HISTORY; i < all.length; i++) {
                if (i > all.length - MAX_HISTORY) {
                    sb.append(',');
                }
                sb.append(all[i]);
            }
            updated = sb.toString();
        }
        tag.putString("sb_ricochet_history", updated);
    }

    private static double effectScale(int hitsDone, int rank) {
        double decay = 1.0 - BalanceConfig.dbl("ricochet", "damage_decay_pct") / 100.0;
        return Math.pow(decay, hitsDone);
    }

    private static void applyPotionEffects(AbstractArrow arrow, Player shooter, LivingEntity target,
            int hitsDone, int rank) {
        if (shooter == null) {
            return;
        }
        ItemStack ammo = arrow.getPickupItemStackOrigin();
        net.minecraft.world.item.alchemy.PotionContents contents = ammo.getOrDefault(
                DataComponents.POTION_CONTENTS, net.minecraft.world.item.alchemy.PotionContents.EMPTY);
        if (contents == null || !contents.hasEffects()) {
            return;
        }
        float scale = (float) effectScale(hitsDone, rank);
        contents.forEachEffect(effect -> target.addEffect(effect, shooter), scale);
    }

    private static int enchantmentLevel(net.minecraft.world.level.Level level, ItemStack stack) {
        try {
            return level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                    .get(ResourceKey.create(Registries.ENCHANTMENT,
                            Identifier.fromNamespaceAndPath(ServerBalance.MODID, "ricochet")))
                    .map(holder -> stack.getEnchantments().getLevel(holder)).orElse(0);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private void removeArrow(UUID uuid, ArrowState state) {
        arrows.remove(uuid);
    }
}
