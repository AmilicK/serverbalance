package com.serverbalance.beacon;

import net.minecraft.world.inventory.BeaconMenu;
import net.minecraft.world.inventory.ContainerData;

public class BeaconPotionData implements ContainerData {
    private final BeaconMenu menu;

    public BeaconPotionData(BeaconMenu menu) {
        this.menu = menu;
    }

    @Override
    public int get(int index) {
        if (index != 0) {
            return 0;
        }
        return this.menu instanceof BeaconMenuPotionAccess access ? access.serverbalance$getPotionSeconds() : 0;
    }

    @Override
    public void set(int index, int value) {
        if (index == 0 && this.menu instanceof BeaconMenuPotionAccess access) {
            access.serverbalance$setClientPotionSeconds(value);
        }
    }

    @Override
    public int getCount() {
        return 1;
    }
}
