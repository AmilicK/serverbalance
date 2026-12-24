package com.serverbalance;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.AnvilUpdateEvent;
import net.neoforged.neoforge.event.brewing.PotionBrewEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.player.TradeWithVillagerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEnchantItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerXpEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Removes the vanilla Mending enchantment from normal play and replaces it with a
 * potion effect brewed from a phantom membrane: while the effect is active, XP orbs
 * repair damaged gear instead of adding experience.
 */
public class MendingEvents {

    // ---------------------------------------------------------------------------------------------
    // Enchantment removal
    // ---------------------------------------------------------------------------------------------

    public static boolean hasMending(ItemEnchantments enchantments) {
        if (enchantments == null || enchantments.isEmpty()) {
            return false;
        }
        for (var entry : enchantments.entrySet()) {
            if (entry.getKey().is(Enchantments.MENDING)) {
                return true;
            }
        }
        return false;
    }

    public static boolean removeMending(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        boolean changed = false;
        if (hasMending(stack.get(DataComponents.ENCHANTMENTS))) {
            EnchantmentHelper.updateEnchantments(stack, mutable -> mutable.removeIf(holder -> holder.is(Enchantments.MENDING)));
            changed = true;
        }
        if (hasMending(stack.get(DataComponents.STORED_ENCHANTMENTS))) {
            EnchantmentHelper.updateEnchantments(stack, mutable -> mutable.removeIf(holder -> holder.is(Enchantments.MENDING)));
            changed = true;
        }
        ItemContainerContents container = stack.get(DataComponents.CONTAINER);
        if (container != null) {
            List<ItemStack> items = new ArrayList<>();
            boolean containerChanged = false;
            for (ItemStack inner : container.itemCopies().toList()) {
                ItemStack copy = inner.copy();
                if (!copy.isEmpty() && removeMending(copy)) {
                    containerChanged = true;
                }
                items.add(copy);
            }
            if (containerChanged) {
                stack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(items));
                changed = true;
            }
        }
        return changed;
    }

    private static void stripStack(ItemStack stack) {
        if (BalanceConfig.bool("mending", "enabled") && BalanceConfig.bool("mending", "strip_from_items")) {
            removeMending(stack);
        }
    }

    private static void stripPlayer(ServerPlayer player) {
        stripStack(player.getMainHandItem());
        stripStack(player.getOffhandItem());
        for (EquipmentSlot slot : EquipmentSlot.VALUES) {
            stripStack(player.getItemBySlot(slot));
        }
        Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            stripStack(inventory.getItem(i));
        }
    }

    @SubscribeEvent
    public void onPlayerTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (player.level().isClientSide() || !(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        ServerBalance.PlayerState state = ServerBalance.PlayerState.of(player);
        // XP repair is only valid for the orb that was just picked up.
        state.pendingXpRepair = false;

        if (!BalanceConfig.bool("mending", "enabled") || !BalanceConfig.bool("mending", "strip_from_items")) {
            return;
        }
        int interval = BalanceConfig.integer("mending", "strip_interval_ticks");
        if (interval > 0 && player.level().getGameTime() % interval == 0L) {
            stripPlayer(serverPlayer);
            var box = player.getBoundingBox().inflate(64.0);
            for (ItemEntity itemEntity : player.level().getEntitiesOfClass(ItemEntity.class, box)) {
                stripStack(itemEntity.getItem());
            }
        }
    }

    @SubscribeEvent
    public void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            stripPlayer(player);
        }
    }

    @SubscribeEvent
    public void onItemPickup(ItemEntityPickupEvent.Pre event) {
        if (event.getPlayer().level().isClientSide()) {
            return;
        }
        ItemEntity itemEntity = event.getItemEntity();
        stripStack(itemEntity.getItem());
    }

    @SubscribeEvent
    public void onAnvilUpdate(AnvilUpdateEvent event) {
        if (!BalanceConfig.bool("mending", "enabled")) {
            return;
        }
        ItemStack output = event.getOutput();
        if (output.isEmpty()) {
            return;
        }
        ItemStack copy = output.copy();
        if (removeMending(copy)) {
            event.setOutput(copy);
        }
    }

    @SubscribeEvent
    public void onEnchantItem(PlayerEnchantItemEvent event) {
        if (!BalanceConfig.bool("mending", "enabled")) {
            return;
        }
        ItemStack item = event.getEnchantedItem();
        if (removeMending(item)) {
            event.getEnchantments().removeIf(instance -> instance.enchantment().is(Enchantments.MENDING));
        }
    }

    @SubscribeEvent
    public void onContainerOpen(PlayerContainerEvent.Open event) {
        if (!BalanceConfig.bool("mending", "enabled")) {
            return;
        }
        AbstractContainerMenu menu = event.getContainer();
        boolean changed = false;
        for (Slot slot : menu.slots) {
            ItemStack stack = slot.getItem();
            if (!stack.isEmpty()) {
                ItemStack copy = stack.copy();
                if (removeMending(copy)) {
                    slot.set(copy);
                    slot.setChanged();
                    changed = true;
                }
            }
        }
        if (menu instanceof MerchantMenu merchantMenu) {
            changed |= scrubOffers(event.getEntity(), merchantMenu.getOffers());
        }
        if (changed) {
            menu.broadcastChanges();
        }
    }

    @SubscribeEvent
    public void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (!BalanceConfig.bool("mending", "enabled") || event.getEntity().level().isClientSide()) {
            return;
        }
        if (event.getTarget() instanceof AbstractVillager villager) {
            scrubOffers(event.getEntity(), villager.getOffers());
        }
    }

    @SubscribeEvent
    public void onTrade(TradeWithVillagerEvent event) {
        if (!BalanceConfig.bool("mending", "enabled")) {
            return;
        }
        scrubOffer(event.getEntity(), event.getMerchantOffer());
        if (event.getEntity() instanceof ServerPlayer player) {
            stripPlayer(player);
        }
    }

    private static boolean scrubOffers(Player player, MerchantOffers offers) {
        boolean changed = false;
        for (MerchantOffer offer : offers) {
            changed |= scrubOffer(player, offer);
        }
        return changed;
    }

    private static boolean scrubOffer(Player player, MerchantOffer offer) {
        ItemStack result = offer.getResult();
        if (result.isEmpty()) {
            return false;
        }
        if (!hasMending(result.get(DataComponents.ENCHANTMENTS)) && !hasMending(result.get(DataComponents.STORED_ENCHANTMENTS))) {
            return false;
        }
        removeMending(result);
        if (result.is(Items.ENCHANTED_BOOK)
                && !hasMending(result.get(DataComponents.STORED_ENCHANTMENTS))
                && result.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY).isEmpty()) {
            Holder<Enchantment> fallback = enchantment(player, Enchantments.UNBREAKING);
            if (fallback != null) {
                result.enchant(fallback, 1);
            }
        }
        return true;
    }

    private static @org.jspecify.annotations.Nullable Holder<Enchantment> enchantment(Player player, net.minecraft.resources.ResourceKey<Enchantment> key) {
        return player.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(key).map(holder -> (Holder<Enchantment>) holder).orElse(null);
    }

    // ---------------------------------------------------------------------------------------------
    // Mending potion effect
    // ---------------------------------------------------------------------------------------------

    @SubscribeEvent
    public void onBrew(PotionBrewEvent.Pre event) {
        ItemStack ingredient = event.getItem(3);
        if (ingredient.isEmpty() || !ingredient.is(Items.PHANTOM_MEMBRANE)) {
            return;
        }
        if (!BalanceConfig.bool("mending", "enabled") || !BalanceConfig.bool("mending", "potion_enabled")) {
            // Keep the custom brewing recipe from silently brewing a vanilla fallback potion.
            event.setCanceled(true);
            return;
        }
        int duration = BalanceConfig.integer("mending", "potion_duration_ticks");
        boolean changed = false;
        for (int i = 0; i < 3; i++) {
            ItemStack bottle = event.getItem(i);
            if (!bottle.is(Items.POTION)) {
                continue;
            }
            PotionContents contents = bottle.get(net.minecraft.core.component.DataComponents.POTION_CONTENTS);
            if (contents == null) {
                continue;
            }
            PotionContents withEffect = contents.withEffectAdded(new MobEffectInstance(ServerBalance.MENDING, duration, 0, false, true, true));
            PotionContents updated = new PotionContents(withEffect.potion(), withEffect.customColor(),
                    withEffect.customEffects(), java.util.Optional.of("mending"));
            ItemStack result = bottle.copy();
            result.set(net.minecraft.core.component.DataComponents.POTION_CONTENTS, updated);
            event.setItem(i, result);
            changed = true;
        }
        if (changed) {
            ingredient.shrink(1);
            event.setItem(3, ingredient.isEmpty() ? ItemStack.EMPTY : ingredient);
        }
        event.setCanceled(true);
    }

    @SubscribeEvent
    public void onPickupXp(PlayerXpEvent.PickupXp event) {
        if (!BalanceConfig.bool("mending", "enabled") || !BalanceConfig.bool("mending", "potion_enabled")) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player) || !player.hasEffect(ServerBalance.MENDING)) {
            return;
        }
        ServerBalance.PlayerState.of(player).pendingXpRepair = true;
    }

    @SubscribeEvent
    public void onXpChange(PlayerXpEvent.XpChange event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        ServerBalance.PlayerState state = ServerBalance.PlayerState.of(player);
        if (!state.pendingXpRepair) {
            return;
        }
        state.pendingXpRepair = false;
        if (!BalanceConfig.bool("mending", "enabled") || !BalanceConfig.bool("mending", "potion_enabled")
                || !player.hasEffect(ServerBalance.MENDING)) {
            return;
        }
        int amount = event.getAmount();
        int remaining = repairWithEffect(player, amount);
        event.setAmount(remaining);
        if (BalanceConfig.bool("mending", "show_repair_feedback") && remaining < amount) {
            player.sendOverlayMessage(Component.literal("Починка: восстановлено " + (amount - remaining) + " ед. прочности")
                    .withStyle(ChatFormatting.GREEN));
        }
    }

    private static int repairWithEffect(ServerPlayer player, int amount) {
        List<ItemStack> candidates = new ArrayList<>();
        candidates.add(player.getMainHandItem());
        candidates.add(player.getOffhandItem());
        for (EquipmentSlot slot : EquipmentSlot.VALUES) {
            candidates.add(player.getItemBySlot(slot));
        }
        if (BalanceConfig.bool("mending", "repair_all_inventory")) {
            Inventory inventory = player.getInventory();
            for (int i = 0; i < inventory.getContainerSize(); i++) {
                candidates.add(inventory.getItem(i));
            }
        }
        int perPoint = Math.max(1, BalanceConfig.integer("mending", "repair_per_point"));
        while (amount > 0) {
            List<ItemStack> damaged = new ArrayList<>();
            for (ItemStack stack : candidates) {
                if (!stack.isEmpty() && stack.isDamageableItem() && stack.isDamaged()) {
                    damaged.add(stack);
                }
            }
            if (damaged.isEmpty()) {
                break;
            }
            ItemStack target = damaged.get(player.getRandom().nextInt(damaged.size()));
            int damage = target.getDamageValue();
            int repair = Math.min(damage, amount * perPoint);
            if (repair <= 0) {
                break;
            }
            target.setDamageValue(damage - repair);
            amount -= (repair + perPoint - 1) / perPoint;
        }
        return amount;
    }
}
