package com.serverbalance.beacon;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.item.ItemStackResourceHandler;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;

/** Hopper-side handler for the beacon potion slot (any side). */
public class BeaconPotionItemHandler extends ItemStackResourceHandler {
    private final BeaconPotionAccess beacon;

    public BeaconPotionItemHandler(BeaconPotionAccess beacon) {
        this.beacon = beacon;
    }

    @Override
    protected ItemStack getStack() {
        return this.beacon.serverbalance$getPotionSlot();
    }

    @Override
    protected void setStack(ItemStack stack) {
        this.beacon.serverbalance$setPotionSlot(stack);
    }

    @Override
    protected boolean isValid(ItemResource resource) {
        Item item = resource.value();
        return isPotionItem(item) || item == Items.GLASS_BOTTLE;
    }

    @Override
    protected int getCapacity(ItemResource resource) {
        return 1;
    }

    private static boolean isPotionItem(Item item) {
        return item == Items.POTION;
    }

    @Override
    public long getCapacityAsLong(int index, ItemResource resource) {
        if (index != 0) {
            return 0;
        }
        if (index != 0) {
            return 0;
        }
        if (resource.isEmpty()) {
            return 1;
        }
        // While a glass bottle sits in the slot, keep reporting spare room so hoppers
        // still try to insert potions; insert() consumes the potion and keeps the bottle.
        if (resource.value() == Items.GLASS_BOTTLE) {
            return 2;
        }
        return isValid(resource) ? 1 : 0;
    }

    @Override
    public int insert(int index, ItemResource resource, int amount, TransactionContext transaction) {
        if (index != 0 || amount <= 0 || !isPotionItem(resource.value())) {
            return 0;
        }
        ItemStack potion = resource.toStack(1);
        if (this.beacon.serverbalance$startPotion(potion)) {
            return 1;
        }
        return 0;
    }
}
