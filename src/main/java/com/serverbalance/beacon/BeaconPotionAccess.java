package com.serverbalance.beacon;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Implemented by the BeaconBlockEntity mixin. */
public interface BeaconPotionAccess {
    ItemStack serverbalance$getPotionSlot();

    void serverbalance$setPotionSlot(ItemStack stack);

    ItemStack serverbalance$getPotionSource();

    int serverbalance$getPotionTicks();

    /** Called when the player presses the beacon's Done button: consumes the pending potion only if the pyramid is fully built. */
    void serverbalance$confirmPotion();

    boolean serverbalance$startPotion(ItemStack potion);

    void serverbalance$tickPotion(Level level, BlockPos pos);

    void serverbalance$dropPotion(BlockPos pos);
}
