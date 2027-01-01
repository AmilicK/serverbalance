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
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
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
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.AbstractCauldronBlock;
import net.minecraft.world.phys.AABB;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.brewing.PotionBrewEvent;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Potion toxicity, potion pouch, potion mixing, cauldron AoE and special effects.
 *
 * <p>The alchemist belt was reworked into a {@linkplain #isPouch(ItemStack) pouch}
 * (`serverbalance:alchemist_belt`) that stores up to 16 potions in its custom data.
 * Hovering shows the contents; right-click with a potion in the offhand fills the
 * pouch; right-click drinks the last potion, Shift+right-click drinks the first.</p>
 */
public class AlchemyEvents {

    private static final String POUCH_CONTENTS = "serverbalance:contents";
    /** Вместимость мешочка (зелий) — берётся из конфига модуля alchemy. */
    private static int pouchMaxSlots() {
        return BalanceConfig.integer("alchemy", "pouch_capacity");
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    public static boolean isPouch(ItemStack stack) {
        return stack.is(ServerBalance.ALCHEMIST_BELT.get());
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
        // keep the config flag for compatibility; pouch is not worn so no reduction anymore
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
        } else if (!player.isCreative()) {
            int amp = Math.min(99, lvl - 1);
            player.addEffect(new MobEffectInstance(ServerBalance.TOXICITY_EFFECT, 60, amp, false, true, true));
        }
    }

    private static void overdose(ServerPlayer player) {
        ServerLevel level = player.level();
        player.sendOverlayMessage(Component.translatable("bal.alchemy.overdose")
                .withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD));
        ThreatState.onOverdose(player);
        int poison = BalanceConfig.integer("alchemy", "overdose_poison_ticks");
        int nausea = BalanceConfig.integer("alchemy", "overdose_nausea_ticks");
        int weakness = BalanceConfig.integer("alchemy", "overdose_weakness_ticks");
        if (!player.isCreative()) {
            if (poison > 0) {
                player.addEffect(new MobEffectInstance(MobEffects.POISON, poison, 0));
            }
            if (nausea > 0) {
                player.addEffect(new MobEffectInstance(MobEffects.NAUSEA, nausea, 0));
            }
            if (weakness > 0) {
                player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, weakness, 0));
            }
        }
        double damage = BalanceConfig.dbl("alchemy", "overdose_damage");
        if (damage > 0.0) {
            player.hurtServer(level, player.damageSources().magic(), (float) damage);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Pouch contents (stored in minecraft:custom_data)
    // ---------------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static ListTag readContents(ItemStack pouch) {
        CustomData cd = pouch.get(DataComponents.CUSTOM_DATA);
        if (cd == null || !cd.contains(POUCH_CONTENTS)) {
            return new ListTag();
        }
        CompoundTag tag = cd.copyTag();
        return tag.getListOrEmpty(POUCH_CONTENTS);
    }

    private static void writeContents(ItemStack pouch, ListTag contents) {
        // Сохраняем прочие ключи custom_data — заменяем только наш список содержимого.
        CompoundTag tag = pouch.get(DataComponents.CUSTOM_DATA) != null
                ? pouch.get(DataComponents.CUSTOM_DATA).copyTag()
                : new CompoundTag();
        tag.put(POUCH_CONTENTS, contents);
        pouch.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    private static CompoundTag stackToTag(ItemStack stack) {
        DataResult<Tag> encoded = ItemStack.CODEC.encodeStart(NbtOps.INSTANCE, stack);
        Optional<Tag> opt = encoded.result();
        if (opt.isPresent() && opt.get() instanceof CompoundTag compoundTag) {
            return compoundTag;
        }
        return new CompoundTag();
    }

    /** null, если сериализация не удалась (нельзя списывать предмет без успешной записи). */
    private static @org.jspecify.annotations.Nullable CompoundTag tryStackToTag(ItemStack stack) {
        DataResult<Tag> encoded = ItemStack.CODEC.encodeStart(NbtOps.INSTANCE, stack);
        Optional<Tag> opt = encoded.result();
        if (opt.isPresent() && opt.get() instanceof CompoundTag compoundTag && !compoundTag.isEmpty()) {
            return compoundTag;
        }
        return null;
    }

    private static ItemStack tagToStack(RegistryAccess registryAccess, CompoundTag tag) {
        // Note: ItemStack.CODEC is registry-free (items by name); registryAccess kept for future-proofing.
        DataResult<ItemStack> parsed = ItemStack.CODEC.parse(NbtOps.INSTANCE, tag);
        Optional<ItemStack> opt = parsed.result();
        return opt.isPresent() ? opt.get() : ItemStack.EMPTY;
    }

    private static boolean hasEffects(ItemStack potion) {
        PotionContents contents = potion.get(DataComponents.POTION_CONTENTS);
        return contents != null && contents.hasEffects();
    }

    /**
     * Right-click on the pouch: drink the last potion. Shift+right-click: drink the first.
     * The emptied bottle (if any) goes back into the player's inventory.
     */
    @SubscribeEvent
    public void onPouchRightClick(PlayerInteractEvent.RightClickItem event) {
        if (!BalanceConfig.bool("alchemy", "enabled")
                || event.getEntity().level().isClientSide()
                || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        ItemStack stack = event.getItemStack();
        if (!isPouch(stack)) {
            return;
        }

        // Наполнение: ПКМ мешочком, когда во второй руке зелье с эффектами.
        if (fillPouch(player, stack)) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            return;
        }

        ListTag contents = readContents(stack);
        if (contents.isEmpty()) {
            player.sendOverlayMessage(Component.translatable("bal.pouch.no_potions")
                    .withStyle(ChatFormatting.GRAY));
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            return;
        }

        int index = player.isShiftKeyDown() ? 0 : contents.size() - 1;
        CompoundTag entry = contents.getCompoundOrEmpty(index);
        ItemStack potion = tagToStack(player.level().registryAccess(), entry);

        if (potion.isEmpty() || !isPotion(potion) || !hasEffects(potion)) {
            player.sendOverlayMessage(Component.translatable("bal.pouch.empty")
                    .withStyle(ChatFormatting.GRAY));
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            return;
        }

        PotionContents pc = potion.get(DataComponents.POTION_CONTENTS);
        if (pc != null) {
            pc.applyToLivingEntity(player, 1.0F);
        }

        potion.shrink(1);
        if (potion.isEmpty()) {
            contents.remove(index);
        } else {
            contents.set(index, stackToTag(potion));
        }
        writeContents(stack, contents);

        ItemStack bottle = new ItemStack(Items.GLASS_BOTTLE);
        if (!player.addItem(bottle)) {
            player.level().addFreshEntity(new ItemEntity(player.level(), player.getX(), player.getY(), player.getZ(), bottle));
        }

        int remaining = contents.size();
        player.sendOverlayMessage(Component.translatable(
                player.isShiftKeyDown() ? "bal.pouch.drink_first" : "bal.pouch.drink_last",
                remaining)
                .withStyle(ChatFormatting.GREEN));
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    /**
     * Наполнение мешочка: зелье из второй руки добавляется в содержимое.
     * Сначала успешная сериализация, затем списание предмета. Возвращает true,
     * если событие обработано (в т.ч. когда мешочек полон).
     */
    private static boolean fillPouch(ServerPlayer player, ItemStack pouch) {
        ItemStack offhand = player.getItemInHand(InteractionHand.OFF_HAND);
        if (!isPotion(offhand) || !hasEffects(offhand)) {
            return false;
        }
        ListTag contents = readContents(pouch);
        if (contents.size() >= pouchMaxSlots()) {
            player.sendOverlayMessage(Component.translatable("bal.pouch.full")
                    .withStyle(ChatFormatting.RED));
            return true;
        }
        CompoundTag entry = tryStackToTag(offhand.copyWithCount(1));
        if (entry == null) {
            // Сериализация не удалась — предмет не списываем, ничего не меняем.
            return true;
        }
        contents.add(entry);
        writeContents(pouch, contents);
        offhand.shrink(1);
        player.sendOverlayMessage(Component.translatable("bal.pouch.filled", contents.size())
                .withStyle(ChatFormatting.GREEN));
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                net.minecraft.sounds.SoundEvents.BUNDLE_INSERT, SoundSource.PLAYERS, 0.8F, 1.0F);
        return true;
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
        player.sendOverlayMessage(Component.translatable("bal.alchemy.cauldron", affected)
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
            event.getPlayer().sendOverlayMessage(Component.translatable("bal.alchemy.anti_teleport")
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
