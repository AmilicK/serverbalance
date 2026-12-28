package com.serverbalance;

import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Тикает и сбрасывает кулдаун рывка трезубца (модуль riptide_exhaustion).
 * Сохраняется в persistent data игрока, поэтому переживает перезаход.
 */
public class RiptideExhaustionEvents {

    private static final String TAG_COOLDOWN = "sb_riptide_cooldown";

    public RiptideExhaustionEvents() {
    }

    @SubscribeEvent
    public void onPlayerTickPost(PlayerTickEvent.Post event) {
        if (!BalanceConfig.bool("riptide_exhaustion", "enabled")) {
            return;
        }
        Player player = event.getEntity();
        if (player.level().isClientSide()) {
            return;
        }

        var tag = player.getPersistentData();
        int cooldown = tag.getInt(TAG_COOLDOWN).orElse(0);
        if (cooldown > 0) {
            tag.putInt(TAG_COOLDOWN, cooldown - 1);
        }
    }
}
