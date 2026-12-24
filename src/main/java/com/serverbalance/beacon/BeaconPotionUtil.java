package com.serverbalance.beacon;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class BeaconPotionUtil {
    private BeaconPotionUtil() {}

    /** Only drinkable potions are accepted by the beacon. */
    public static boolean isPotion(ItemStack stack) {
        return !stack.isEmpty() && stack.is(Items.POTION);
    }
}
