package com.serverbalance;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Коллективная сложность: события роста угрозы, остывание, распределение наказания по тирам
 * и «откуп» убийством Дракона Края (каждое убийство — +50% к его максимальному HP).
 */
public class CollectiveDifficultyEvents {

    private static final EquipmentSlot[] ARMOR_SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };

    private static final int ELITE_EFFECT_TICKS = 24000; // 20 минут
    private static final double HUNTER_CHUNK_STRESS = 0.5;

    // ---------------------------------------------------------------------------------------------
    // Жизненный цикл
    // ---------------------------------------------------------------------------------------------

    @SubscribeEvent
    public void onServerAboutToStart(ServerAboutToStartEvent event) {
        BalanceConfig.ensureLoaded(event.getServer());
        ThreatState.load(event.getServer());
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        ThreatState.saveNow();
    }

    // ---------------------------------------------------------------------------------------------
    // Триггеры роста угрозы
    // ---------------------------------------------------------------------------------------------

    @SubscribeEvent
    public void onDeath(LivingDeathEvent event) {
        LivingEntity entity = event.getEntity();
        if (entity.level().isClientSide()) {
            return;
        }
        if (!BalanceConfig.bool("collective_difficulty", "enabled")) {
            return;
        }

        if (entity instanceof ServerPlayer player) {
            boolean totemCooldown = player.level().getGameTime() < player.getData(ServerBalance.TOTEM_READY_AT.get());
            ThreatState.onPlayerDeath(player, totemCooldown);
            return;
        }

        if (entity instanceof EnderDragon) {
            ServerPlayer killer = event.getSource().getEntity() instanceof ServerPlayer sp ? sp : null;
            ThreatState.onDragonKill(killer);
            return;
        }

        if (event.getSource().getEntity() instanceof ServerPlayer killer
                && entity.level() instanceof ServerLevel level) {
            ThreatState.onMobKill(killer, entity, level);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Дракон Края: рост максимального HP (+50% за убийство)
    // ---------------------------------------------------------------------------------------------

    @SubscribeEvent
    public void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        if (!(event.getEntity() instanceof EnderDragon dragon)) {
            return;
        }
        if (!BalanceConfig.bool("collective_difficulty", "enabled")) {
            return;
        }
        applyDragonHealth(dragon);
    }

    private static void applyDragonHealth(EnderDragon dragon) {
        AttributeInstance attr = dragon.getAttribute(Attributes.MAX_HEALTH);
        if (attr == null) {
            return;
        }
        double target = ThreatState.state() != null ? ThreatState.state().dragonMaxHealth() : 200.0;
        double oldBase = attr.getBaseValue();
        boolean atFullHealth = dragon.getHealth() >= oldBase - 0.5;
        attr.setBaseValue(target);
        if (atFullHealth) {
            dragon.setHealth((float) target);
        } else if (dragon.getHealth() > target) {
            dragon.setHealth((float) target);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Модификация мобов при спавне (тиры)
    // ---------------------------------------------------------------------------------------------

    @SubscribeEvent
    public void onFinalizeSpawn(FinalizeSpawnEvent event) {
        Mob mob = event.getEntity();
        if (mob.level().isClientSide()) {
            return;
        }
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (!BalanceConfig.bool("collective_difficulty", "enabled")) {
            return;
        }
        if (!(mob instanceof Enemy) || mob instanceof EnderDragon || mob instanceof WitherBoss) {
            return;
        }
        if (mob.getPersistentData().getBooleanOr(ThreatState.TAG_APPLIED, false)) {
            return;
        }
        ThreatState st = ThreatState.state();
        if (st == null) {
            return;
        }

        ServerPlayer nearest = level.getNearestPlayer(mob, 64.0) instanceof ServerPlayer sp ? sp : null;
        double threat = nearest != null ? st.threatAt(level, mob.chunkPosition()) : st.globalThreat();
        if (nearest != null) {
            threat *= newbieFactor(nearest);
        }
        if (threat < 0.05) {
            return;
        }
        applyThreat(mob, level, threat);
        mob.getPersistentData().putBoolean(ThreatState.TAG_APPLIED, true);
    }

    /** Множитель для новичков/только что возродившихся (общий тир мира не меняется). */
    private static double newbieFactor(ServerPlayer player) {
        if (!ThreatState.isNewbie(player)) {
            return 1.0;
        }
        return BalanceConfig.dbl("collective_difficulty", "newbie_dampen_factor");
    }

    private static void applyThreat(Mob mob, ServerLevel level, double threat) {
        RandomSource rng = mob.getRandom();
        double maxHpPct = BalanceConfig.dbl("collective_difficulty", "max_health_bonus_pct");
        double maxDmgPct = BalanceConfig.dbl("collective_difficulty", "max_damage_bonus_pct");

        // HP-бонус (кап характеристикой max_health_bonus_pct; threat <= 1.0)
        AttributeInstance hp = mob.getAttribute(Attributes.MAX_HEALTH);
        if (hp != null) {
            double mul = 1.0 + Math.min(1.0, threat) * maxHpPct;
            if (mul > 1.0001) {
                double newMax = hp.getBaseValue() * mul;
                hp.setBaseValue(newMax);
                mob.setHealth((float) newMax);
            }
        }

        if (threat >= 0.30) {
            double progress = (threat - 0.30) / 0.70;
            AttributeInstance dmg = mob.getAttribute(Attributes.ATTACK_DAMAGE);
            if (dmg != null) {
                dmg.setBaseValue(dmg.getBaseValue() * (1.0 + threat * maxDmgPct));
            }
            AttributeInstance follow = mob.getAttribute(Attributes.FOLLOW_RANGE);
            if (follow != null) {
                follow.setBaseValue(follow.getBaseValue() * (1.0 + 0.45 * progress));
            }
            AttributeInstance speed = mob.getAttribute(Attributes.MOVEMENT_SPEED);
            if (speed != null) {
                speed.setBaseValue(speed.getBaseValue() * (1.0 + 0.15 * progress));
            }
            if (rng.nextDouble() < 0.35 * progress) {
                equipRandomArmor(mob, level, progress);
            }
        }

        boolean elite = false;
        if (threat >= 0.60) {
            // «чаще группы»: с шансом призвать 1-2 дополнительных моба того же типа
            double groupChance = 0.25 * ((threat - 0.60) / 0.40);
            if (rng.nextDouble() < groupChance) {
                spawnExtraGroup(mob, level);
            }
            double eliteStart = BalanceConfig.dbl("collective_difficulty", "elite_threshold");
            if (threat >= eliteStart) {
                double span = Math.max(0.05, 1.0 - eliteStart);
                double chance = BalanceConfig.dbl("collective_difficulty", "elite_base_chance")
                        * Math.min(1.0, (threat - eliteStart) / span + 0.15);
                if (rng.nextDouble() < chance) {
                    elite = true;
                }
            }
        }

        boolean hunter = false;
        if (threat >= 0.85) {
            double stress = ThreatState.state().chunkStressAt(level, mob.chunkPosition());
            if (stress >= HUNTER_CHUNK_STRESS) {
                hunter = true;
            }
            if (Level.NETHER.equals(level.dimension()) && mob.getY() >= BalanceConfig.integer("nether", "height")) {
                hunter = true;
            }
        }

        if (elite || hunter) {
            applyElite(mob, hunter, threat);
        }
    }

    private static void equipRandomArmor(Mob mob, ServerLevel level, double progress) {
        RandomSource rng = mob.getRandom();
        int tier = rng.nextInt(3); // 0: кожа, 1: кольчуга, 2: железо
        int pieces = 1 + rng.nextInt(3);
        for (int i = 0; i < pieces; i++) {
            EquipmentSlot slot = ARMOR_SLOTS[rng.nextInt(ARMOR_SLOTS.length)];
            if (!mob.getItemBySlot(slot).isEmpty()) {
                continue;
            }
            ItemStack stack = new ItemStack(armorItem(slot, tier));
            if (rng.nextDouble() < 0.10 + 0.35 * progress) {
                stack = EnchantmentHelper.enchantItem(rng, stack, 5 + rng.nextInt(15),
                        level.registryAccess(), Optional.empty());
            }
            mob.setItemSlot(slot, stack);
        }
    }

    private static Item armorItem(EquipmentSlot slot, int tier) {
        return switch (slot) {
            case HEAD -> tier == 0 ? Items.LEATHER_HELMET : tier == 1 ? Items.CHAINMAIL_HELMET : Items.IRON_HELMET;
            case CHEST -> tier == 0 ? Items.LEATHER_CHESTPLATE
                    : tier == 1 ? Items.CHAINMAIL_CHESTPLATE : Items.IRON_CHESTPLATE;
            case LEGS -> tier == 0 ? Items.LEATHER_LEGGINGS
                    : tier == 1 ? Items.CHAINMAIL_LEGGINGS : Items.IRON_LEGGINGS;
            case FEET -> tier == 0 ? Items.LEATHER_BOOTS : tier == 1 ? Items.CHAINMAIL_BOOTS : Items.IRON_BOOTS;
            default -> Items.LEATHER_BOOTS;
        };
    }

    private static void spawnExtraGroup(Mob mob, ServerLevel level) {
        int extra = 1 + mob.getRandom().nextInt(2);
        for (int i = 0; i < extra; i++) {
            Entity e = mob.getType().create(level, EntitySpawnReason.MOB_SUMMONED);
            if (e == null) {
                return;
            }
            e.getPersistentData().putBoolean(ThreatState.TAG_APPLIED, true);
            e.setPos(
                    mob.getX() + (mob.getRandom().nextDouble() - 0.5) * 4.0,
                    mob.getY(),
                    mob.getZ() + (mob.getRandom().nextDouble() - 0.5) * 4.0);
            level.addFreshEntity(e);
        }
    }

    private static void applyElite(Mob mob, boolean hunter, double threat) {
        RandomSource rng = mob.getRandom();
        List<Holder<MobEffect>> pool = new ArrayList<>(List.of(
                MobEffects.SPEED, MobEffects.STRENGTH, MobEffects.RESISTANCE,
                MobEffects.FIRE_RESISTANCE, MobEffects.REGENERATION));
        int count = 1 + rng.nextInt(2);
        for (int i = 0; i < count && !pool.isEmpty(); i++) {
            Holder<MobEffect> effect = pool.remove(rng.nextInt(pool.size()));
            mob.addEffect(new MobEffectInstance(effect, ELITE_EFFECT_TICKS, 0, false, true));
        }
        if (rng.nextDouble() < 0.4) {
            mob.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        }
        if (hunter) {
            // «Охотник» из перегретого чанка / Ада: сильнее, быстрее, не пропадает
            AttributeInstance hp = mob.getAttribute(Attributes.MAX_HEALTH);
            if (hp != null) {
                double newMax = hp.getBaseValue() * 1.25;
                hp.setBaseValue(newMax);
                mob.setHealth((float) newMax);
            }
            AttributeInstance dmg = mob.getAttribute(Attributes.ATTACK_DAMAGE);
            if (dmg != null) {
                dmg.setBaseValue(dmg.getBaseValue() * 1.15);
            }
            mob.addEffect(new MobEffectInstance(MobEffects.SPEED, ELITE_EFFECT_TICKS, 1, false, true));
            mob.setCustomName(net.minecraft.network.chat.Component.translatable("bal.threat.hunter"));
            mob.setCustomNameVisible(true);
            mob.setPersistenceRequired();
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Тик: остывание + риск 3-го тира
    // ---------------------------------------------------------------------------------------------

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % 100 != 0) {
            return;
        }
        ThreatState.tick(server);
        ChunkSpawnLimit.tick(server);
        if (!BalanceConfig.bool("collective_difficulty", "enabled")) {
            return;
        }
        ThreatState st = ThreatState.state();
        if (st == null || st.globalThreat() < 0.85) {
            return;
        }
        int netherHeight = BalanceConfig.integer("nether", "height");
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.level().isClientSide()) {
                continue;
            }
            if (Level.NETHER.equals(player.level().dimension()) && player.getY() >= netherHeight) {
                if (player.level() instanceof ServerLevel sl) {
                    player.hurtServer(sl, player.damageSources().magic(), 1.0F);
                }
            }
        }
    }

    /** Вызывается при провале в Изнаначало: на 3-м тире риск выше. */
    public static void onLiminalPull(ServerPlayer player) {
        if (player.level().isClientSide()) {
            return;
        }
        if (!BalanceConfig.bool("collective_difficulty", "enabled")) {
            return;
        }
        ThreatState st = ThreatState.state();
        if (st == null) {
            return;
        }
        double threat = player.level() instanceof ServerLevel sl
                ? st.threatAt(sl, player.chunkPosition()) : st.globalThreat();
        if (threat < 0.85) {
            return;
        }
        if (player.isCreative()) {
            return;
        }
        player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 200, 1, false, true));
        player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 200, 0, false, true));
    }
}
