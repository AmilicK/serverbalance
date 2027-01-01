package com.serverbalance;

import com.serverbalance.beacon.BeaconMenuPotionAccess;
import com.serverbalance.mixin.AbstractContainerScreenAccessor;
import java.util.ArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.BeaconScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

/** Tooltip only; slot background is drawn once by BeaconScreenMixin. */
public class BeaconHudRenderer {
    @SubscribeEvent
    public void onRenderForeground(ScreenEvent.Render.Foreground event) {
        if (!(event.getScreen() instanceof BeaconScreen screen)
                || !(screen.getMenu() instanceof BeaconMenuPotionAccess access)) {
            return;
        }
        var graphics = event.getGuiGraphics();
        var position = (AbstractContainerScreenAccessor) (Object) screen;
        int x = graphics.mouseX() - position.serverbalance$getLeftPos();
        int y = graphics.mouseY() - position.serverbalance$getTopPos();
        if (x < 112 || x >= 128 || y < 110 || y >= 126) {
            return;
        }
        var lines = new ArrayList<net.minecraft.util.FormattedCharSequence>();
        lines.add(Component.translatable("bal.beacon.potion_slot").getVisualOrderText());
        int seconds = access.serverbalance$getPotionSeconds();
        if (seconds > 0) {
            lines.add(Component.translatable("bal.beacon.potion_remaining",
                    String.format("%d:%02d", seconds / 60, seconds % 60)).getVisualOrderText());
        }
        graphics.setTooltipForNextFrame(Minecraft.getInstance().font, lines,
                graphics.mouseX(), graphics.mouseY());
    }
}
