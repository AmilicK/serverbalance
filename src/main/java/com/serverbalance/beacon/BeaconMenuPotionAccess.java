package com.serverbalance.beacon;

/** Implemented by the BeaconMenu mixin. */
public interface BeaconMenuPotionAccess {
    int serverbalance$getPotionSeconds();

    void serverbalance$setClientPotionSeconds(int seconds);

    void serverbalance$onPotionContainerChanged(BeaconPotionContainer container);
}
