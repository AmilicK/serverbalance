package com.serverbalance.beacon;

import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.BeaconMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

public class BeaconPotionContainer extends SimpleContainer {
    private final BeaconMenu menu;
    private boolean silent;

    public BeaconPotionContainer(BeaconMenu menu) {
        super(1);
        this.menu = menu;
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        return BeaconPotionUtil.isPotion(stack);
    }

    @Override
    public int getMaxStackSize() {
        return 1;
    }

    @Override
    public void setChanged() {
        super.setChanged();
        if (!this.silent && this.menu instanceof BeaconMenuPotionAccess access) {
            access.serverbalance$onPotionContainerChanged(this);
        }
    }

    public void setSilently(ItemStack stack) {
        this.silent = true;
        this.setItem(0, stack);
        this.silent = false;
    }

    public static class PotionSlot extends Slot {
        public PotionSlot(BeaconPotionContainer container, int slot, int x, int y) {
            super(container, slot, x, y, Slot.Section.INPUT);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return BeaconPotionUtil.isPotion(stack);
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }
    }
}
