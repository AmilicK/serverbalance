package com.serverbalance;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.AbstractCauldronBlock;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.brewing.PotionBrewEvent;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** Potion toxicity, alchemist belt, potion mixing, weapon oils, cauldron AoE and special effects. */
public class AlchemyEvents {

    public static final String OIL_FIRE = "fire";
    public static final String OIL_VENOM = "venom";
    public static final String OIL_FROST = "frost";

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    public static boolean wearsBelt(Player player) {
        return player.getItemBySlot(EquipmentSlot.LEGS).is(ServerBalance.ALCHEMIST_BELT.get());
    }

    private static boolean isPotion(ItemStack stack) {
        return stack.is(Items.POTION) || stack.is(Items.SPLASH_POTION) || stack.is(Items.LINGERING_POTION);
    }

    private static boolean isWeapon(ItemStack stack) {
        return stack.is(ItemTags.SWORDS) || stack.is(ItemTags.AXES);
    }

    public static double getToxicity(Player player) {
        return player.getData(ServerBalance.TOXICITY.get());
    }

    public static void addToxicity(Player player, double baseAmount, boolean applyBeltReduction) {
        if (!BalanceConfig.bool("alchemy", "enabled") || !(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        double amount = baseAmount;
        if (applyBeltReduction && wearsBelt(player)) {
            amount *= (1.0 - BalanceConfig.dbl("alchemy", "belt_toxicity_reduction"));
        }
        if (amount <= 0.0) {
            return;
        }
        double current = serverPlayer.getData(ServerBalance.TOXICITY.get()) + amount;
        double max = BalanceConfig.dbl("alchemy", "toxicity_max");
        if (max > 0.0 && current >= max) {
            serverPlayer.setData(ServerBalance.TOXICITY.get(), 0.0);
            updateToxicityEffect(serverPlayer, 0);
            overdose(serverPlayer);
        } else {
            serverPlayer.setData(ServerBalance.TOXICITY.get(), Math.max(0.0, current));
            updateToxicityEffect(serverPlayer, current);
        }
    }

    /**
     * Reflects the toxicity level as a visible mob effect: amplifier = level - 1
     * (level 1..100 => amplifier 0..99). The effect decays by one level per second
     * in {@link #onPlayerTick}; at level 0 the effect is removed.
     */
    public static void updateToxicityEffect(ServerPlayer player, double level) {
        int lvl = (int) Math.round(level);
        if (lvl <= 0) {
            player.removeEffect(ServerBalance.TOXICITY_EFFECT);
        } else {
            int amp = Math.min(99, lvl - 1);
            player.addEffect(new MobEffectInstance(ServerBalance.TOXICITY_EFFECT, 60, amp, false, true, true));
        }
    }

    private static void overdose(ServerPlayer player) {
        ServerLevel level = player.level();
        player.sendOverlayMessage(Component.literal("Передозировка алхимией!")
                .withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD));
        int poison = BalanceConfig.integer("alchemy", "overdose_poison_ticks");
        int nausea = BalanceConfig.integer("alchemy", "overdose_nausea_ticks");
        int weakness = BalanceConfig.integer("alchemy", "overdose_weakness_ticks");
        if (poison > 0) {
            player.addEffect(new MobEffectInstance(MobEffects.POISON, poison, 0));
        }
        if (nausea > 0) {
            player.addEffect(new MobEffectInstance(MobEffects.NAUSEA, nausea, 0));
        }
        if (weakness > 0) {
            player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, weakness, 0));
        }
        double damage = BalanceConfig.dbl("alchemy", "overdose_damage");
        if (damage > 0.0) {
            player.hurtServer(level, player.damageSources().magic(), (float) damage);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Toxicity over time + action bar
    // ---------------------------------------------------------------------------------------------

    @SubscribeEvent
    public void onPlayerTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (player.level().isClientSide() || !(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        if (!BalanceConfig.bool("alchemy", "enabled")) {
            return;
        }
        if (player.level().getGameTime() % 20L != 0L) {
            return;
        }
        double current = player.getData(ServerBalance.TOXICITY.get());
        double max = BalanceConfig.dbl("alchemy", "toxicity_max");
        if (max > 0.0 && current >= max) {
            player.setData(ServerBalance.TOXICITY.get(), 0.0);
            updateToxicityEffect(serverPlayer, 0);
            overdose(serverPlayer);
            return;
        }
        if (current > 0.0) {
            // Each level decays once per second (toxicity_decay_per_second, default 1).
            double decay = BalanceConfig.dbl("alchemy", "toxicity_decay_per_second");
            current = Math.max(0.0, current - decay);
            player.setData(ServerBalance.TOXICITY.get(), current);
            updateToxicityEffect(serverPlayer, current);
        }
    }

    @SubscribeEvent
    public void onItemUseFinish(LivingEntityUseItemEvent.Finish event) {
        if (event.getEntity() instanceof Player player && event.getItem().is(Items.POTION)) {
            addToxicity(player, BalanceConfig.dbl("alchemy", "toxicity_per_potion"), true);
        }
    }

    @SubscribeEvent
    public void onItemUseStart(LivingEntityUseItemEvent.Start event) {
        if (!BalanceConfig.bool("alchemy", "enabled") || !(event.getEntity() instanceof Player player)) {
            return;
        }
        if (!event.getItem().is(Items.POTION) || !wearsBelt(player)) {
            return;
        }
        int ticks = BalanceConfig.integer("alchemy", "belt_potion_use_ticks");
        if (ticks > 0 && ticks < event.getDuration()) {
            event.setDuration(ticks);
        }
    }

    /** Shift + right click with an empty main hand while wearing the belt: drink the offhand potion instantly. */
    @SubscribeEvent
    public void onQuickSlot(PlayerInteractEvent.RightClickItem event) {
        if (!BalanceConfig.bool("alchemy", "enabled") || !BalanceConfig.bool("alchemy", "belt_quick_slot")
                || event.getEntity().level().isClientSide() || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (!player.isShiftKeyDown() || !player.getMainHandItem().isEmpty() || !wearsBelt(player)) {
            return;
        }
        ItemStack offhand = player.getOffhandItem();
        if (!offhand.is(Items.POTION)) {
            return;
        }
        PotionContents contents = offhand.get(DataComponents.POTION_CONTENTS);
        if (contents == null) {
            return;
        }
        contents.applyToLivingEntity(player, 1.0F);
        offhand.shrink(1);
        if (offhand.isEmpty()) {
            player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.GLASS_BOTTLE));
        } else {
            player.getInventory().add(new ItemStack(Items.GLASS_BOTTLE));
        }
        addToxicity(player, BalanceConfig.dbl("alchemy", "toxicity_per_potion"), true);
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.GENERIC_DRINK.value(), SoundSource.PLAYERS, 1.0F, 1.0F);
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    // ---------------------------------------------------------------------------------------------
    // Brewing: potion mixing + special potions
    // ---------------------------------------------------------------------------------------------

    @SubscribeEvent
    public void onBrew(PotionBrewEvent.Pre event) {
        ItemStack ingredient = event.getItem(3);
        if (ingredient.isEmpty()) {
            return;
        }
        if (!BalanceConfig.bool("alchemy", "enabled")) {
            // Our brewing recipes must not silently produce vanilla fallback results while alchemy is off.
            if (ingredient.is(Items.POTION) || ingredient.is(Items.ENDER_PEARL) || ingredient.is(Items.WITHER_ROSE)) {
                event.setCanceled(true);
            }
            return;
        }

        // Special potions: awkward/any potion + ender pearl / wither rose.
        if (ingredient.is(Items.ENDER_PEARL) || ingredient.is(Items.WITHER_ROSE)) {
            if (!BalanceConfig.bool("alchemy", "special_potions_enabled")) {
                event.setCanceled(true);
                return;
            }
            Holder<MobEffect> effect = ingredient.is(Items.ENDER_PEARL)
                    ? ServerBalance.ANTI_TELEPORT
                    : ServerBalance.ANTI_WITHER;
            int duration = BalanceConfig.integer("alchemy", "special_potion_duration_ticks");
            boolean changed = false;
            for (int i = 0; i < 3; i++) {
                ItemStack bottle = event.getItem(i);
                if (!bottle.is(Items.POTION)) {
                    continue;
                }
                PotionContents contents = bottle.get(DataComponents.POTION_CONTENTS);
                if (contents == null) {
                    continue;
                }
                PotionContents updated = contents.withEffectAdded(
                        new MobEffectInstance(effect, duration, 0, false, true, true));
                if (updated.potion().isEmpty() && updated.customName().isEmpty()) {
                    updated = new PotionContents(Optional.empty(), updated.customColor(), updated.customEffects(),
                            Optional.of("special"));
                }
                ItemStack result = bottle.copy();
                result.set(DataComponents.POTION_CONTENTS, updated);
                event.setItem(i, result);
                changed = true;
            }
            if (changed) {
                ingredient.shrink(1);
                event.setItem(3, ingredient.isEmpty() ? ItemStack.EMPTY : ingredient);
            }
            event.setCanceled(true);
            return;
        }

        // Potion mixing: the ingredient slot holds a second potion.
        if (ingredient.is(Items.POTION)) {
            if (!BalanceConfig.bool("alchemy", "mixing_enabled")) {
                event.setCanceled(true);
                return;
            }
            PotionContents ingredientContents = ingredient.get(DataComponents.POTION_CONTENTS);
            if (ingredientContents == null || !ingredientContents.hasEffects()) {
                event.setCanceled(true);
                return;
            }
            int maxEffects = BalanceConfig.integer("alchemy", "max_mixed_effects");
            boolean changed = false;
            for (int i = 0; i < 3; i++) {
                ItemStack bottle = event.getItem(i);
                if (!bottle.is(Items.POTION)) {
                    continue;
                }
                PotionContents bottleContents = bottle.get(DataComponents.POTION_CONTENTS);
                if (bottleContents == null) {
                    continue;
                }
                PotionContents mixed = mix(bottleContents, ingredientContents, maxEffects);
                if (mixed == null) {
                    continue;
                }
                ItemStack result = bottle.copy();
                result.set(DataComponents.POTION_CONTENTS, mixed);
                event.setItem(i, result);
                changed = true;
            }
            if (changed) {
                ingredient.shrink(1);
                event.setItem(3, ingredient.isEmpty() ? ItemStack.EMPTY : ingredient);
            }
            event.setCanceled(true);
        }
    }

    private static PotionContents mix(PotionContents base, PotionContents addition, int maxEffects) {
        Set<Holder<MobEffect>> baseEffects = new HashSet<>();
        if (base.potion().isPresent()) {
            for (MobEffectInstance effect : base.potion().get().value().getEffects()) {
                baseEffects.add(effect.getEffect());
            }
        }
        Map<Holder<MobEffect>, MobEffectInstance> merged = new LinkedHashMap<>();
        for (MobEffectInstance effect : addition.getAllEffects()) {
            if (baseEffects.contains(effect.getEffect())) {
                continue;
            }
            merged.merge(effect.getEffect(), effect, AlchemyEvents::mergeEffect);
        }
        for (MobEffectInstance effect : base.customEffects()) {
            merged.merge(effect.getEffect(), effect, AlchemyEvents::mergeEffect);
        }
        if (merged.isEmpty()) {
            return null;
        }
        List<MobEffectInstance> list = new ArrayList<>();
        for (MobEffectInstance effect : merged.values()) {
            if (list.size() >= maxEffects) {
                break;
            }
            list.add(effect);
        }
        Optional<String> name = base.potion().isEmpty() && base.customName().isEmpty()
                ? Optional.of("mixed") : base.customName();
        return new PotionContents(base.potion(), base.customColor(), list, name);
    }

    private static MobEffectInstance mergeEffect(MobEffectInstance a, MobEffectInstance b) {
        int amp = Math.max(a.getAmplifier(), b.getAmplifier());
        int duration;
        if (a.getDuration() < 0 || b.getDuration() < 0) {
            duration = -1;
        } else {
            duration = Math.max(a.getDuration(), b.getDuration());
        }
        return new MobEffectInstance(a.getEffect(), duration, amp, a.isAmbient() && b.isAmbient(), true, true);
    }

    // ---------------------------------------------------------------------------------------------
    // Weapon oils
    // ---------------------------------------------------------------------------------------------

    /** Weapon in main hand + oil in off-hand -> right click in air to coat the weapon. */
    @SubscribeEvent
    public void onOilApply(PlayerInteractEvent.RightClickItem event) {
        if (!BalanceConfig.bool("alchemy", "enabled") || !BalanceConfig.bool("alchemy", "oils_enabled")
                || event.getEntity().level().isClientSide() || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }
        ItemStack weapon = player.getMainHandItem();
        ItemStack oil = player.getOffhandItem();
        if (!isWeapon(weapon)) {
            return;
        }
        String type = oilType(oil);
        if (type == null) {
            return;
        }
        int charges = BalanceConfig.integer("alchemy", "oil_charges");
        CustomData.update(DataComponents.CUSTOM_DATA, weapon, tag -> {
            tag.putString(ServerBalance.TAG_OIL_TYPE, type);
            tag.putInt(ServerBalance.TAG_OIL_CHARGES, charges);
        });
        oil.shrink(1);
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.BOTTLE_EMPTY, SoundSource.PLAYERS, 1.0F, 1.0F);
        player.sendOverlayMessage(Component.literal("Оружие покрыто маслом (" + charges + ")")
                .withStyle(ChatFormatting.GOLD));
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    private static String oilType(ItemStack stack) {
        if (stack.is(ServerBalance.FIRE_OIL.get())) {
            return OIL_FIRE;
        }
        if (stack.is(ServerBalance.VENOM_OIL.get())) {
            return OIL_VENOM;
        }
        if (stack.is(ServerBalance.FROST_OIL.get())) {
            return OIL_FROST;
        }
        return null;
    }

    @SubscribeEvent
    public void onAttack(AttackEntityEvent event) {
        if (!BalanceConfig.bool("alchemy", "enabled") || !BalanceConfig.bool("alchemy", "oils_enabled")
                || event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        ItemStack weapon = player.getMainHandItem();
        if (!isWeapon(weapon) || !(event.getTarget() instanceof LivingEntity target)) {
            return;
        }
        var tag = ServerBalance.customTag(weapon);
        int charges = tag.getIntOr(ServerBalance.TAG_OIL_CHARGES, 0);
        String type = tag.getStringOr(ServerBalance.TAG_OIL_TYPE, "");
        if (charges <= 0 || type.isEmpty()) {
            return;
        }
        switch (type) {
            case OIL_FIRE -> target.igniteForSeconds(BalanceConfig.integer("alchemy", "oil_fire_seconds"));
            case OIL_VENOM -> {
                int ticks = BalanceConfig.integer("alchemy", "oil_poison_ticks");
                if (ticks > 0) {
                    target.addEffect(new MobEffectInstance(MobEffects.POISON, ticks, 0));
                }
            }
            case OIL_FROST -> {
                int ticks = BalanceConfig.integer("alchemy", "oil_frost_ticks");
                if (ticks > 0) {
                    target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, ticks, 1));
                }
            }
            default -> {
                return;
            }
        }
        charges--;
        int remaining = charges;
        CustomData.update(DataComponents.CUSTOM_DATA, weapon, t -> {
            if (remaining <= 0) {
                t.remove(ServerBalance.TAG_OIL_CHARGES);
                t.remove(ServerBalance.TAG_OIL_TYPE);
            } else {
                t.putInt(ServerBalance.TAG_OIL_CHARGES, remaining);
            }
        });
    }

    // ---------------------------------------------------------------------------------------------
    // Cauldron AoE
    // ---------------------------------------------------------------------------------------------

    @SubscribeEvent
    public void onCauldron(PlayerInteractEvent.RightClickBlock event) {
        if (!BalanceConfig.bool("alchemy", "enabled") || !BalanceConfig.bool("alchemy", "cauldron_enabled")
                || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (!(event.getLevel().getBlockState(event.getPos()).getBlock() instanceof AbstractCauldronBlock)) {
            return;
        }
        ItemStack held = event.getItemStack();
        if (!isPotion(held)) {
            return;
        }
        PotionContents contents = held.get(DataComponents.POTION_CONTENTS);
        if (contents == null || !contents.hasEffects()) {
            return;
        }
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        double radius = BalanceConfig.dbl("alchemy", "cauldron_radius");
        float scale = (float) BalanceConfig.dbl("alchemy", "cauldron_duration_scale");
        boolean includeSelf = BalanceConfig.bool("alchemy", "cauldron_include_self");
        AABB box = new AABB(event.getPos()).inflate(radius);
        int affected = 0;
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, box,
                e -> e.isAlive() && (includeSelf || e != player))) {
            contents.applyToLivingEntity(target, scale);
            affected++;
        }
        held.shrink(1);
        level.playSound(null, event.getPos().getX() + 0.5, event.getPos().getY() + 0.5,
                event.getPos().getZ() + 0.5, SoundEvents.GENERIC_SPLASH, SoundSource.BLOCKS, 1.0F, 1.0F);
        level.sendParticles(ParticleTypes.SPLASH, event.getPos().getX() + 0.5, event.getPos().getY() + 0.9,
                event.getPos().getZ() + 0.5, 20, radius * 0.4, 0.2, radius * 0.4, 0.1);
        player.sendOverlayMessage(Component.literal("Зелье из котла: задето существ — " + affected)
                .withStyle(ChatFormatting.LIGHT_PURPLE));
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    // ---------------------------------------------------------------------------------------------
    // Special effects: anti-teleport and anti-wither
    // ---------------------------------------------------------------------------------------------

    @SubscribeEvent
    public void onEnderPearl(EntityTeleportEvent.EnderPearl event) {
        if (event.getPlayer().hasEffect(ServerBalance.ANTI_TELEPORT)) {
            event.setCanceled(true);
            event.getPlayer().sendOverlayMessage(Component.literal("Анти-телепорт: рывок заблокирован")
                    .withStyle(ChatFormatting.LIGHT_PURPLE));
        }
    }

    @SubscribeEvent
    public void onChorus(EntityTeleportEvent.ItemConsumption event) {
        if (event.getEntityLiving().hasEffect(ServerBalance.ANTI_TELEPORT)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onEnderEntity(EntityTeleportEvent.EnderEntity event) {
        if (!(event.getEntityLiving() instanceof Enderman) || !(event.getEntityLiving().level() instanceof ServerLevel level)) {
            return;
        }
        AABB box = event.getEntityLiving().getBoundingBox().inflate(16.0);
        for (Player player : level.getEntitiesOfClass(Player.class, box)) {
            if (player.hasEffect(ServerBalance.ANTI_TELEPORT)) {
                event.setCanceled(true);
                return;
            }
        }
    }

    @SubscribeEvent
    public void onEffectApplicable(MobEffectEvent.Applicable event) {
        if (event.getEntity() instanceof LivingEntity living && living.hasEffect(ServerBalance.ANTI_WITHER)
                && event.getEffectInstance() != null
                && event.getEffectInstance().getEffect().value() == MobEffects.WITHER.value()) {
            event.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
        }
    }

    @SubscribeEvent
    public void onWitherDamage(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof LivingEntity living && living.hasEffect(ServerBalance.ANTI_WITHER)
                && (event.getSource().is(net.minecraft.world.damagesource.DamageTypes.WITHER)
                        || event.getSource().is(net.minecraft.world.damagesource.DamageTypes.WITHER_SKULL))) {
            event.setCanceled(true);
        }
    }
}
