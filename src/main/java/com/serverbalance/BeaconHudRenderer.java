package com.serverbalance;

import com.serverbalance.beacon.BeaconMenuPotionAccess;
import com.serverbalance.mixin.AbstractContainerScreenAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

/**
 * Client-side renderer that draws the beacon potion HUD (frame around the slot,
 * "Зелье" label and the remaining-time counter) on top of the beacon screen via
 * {@link ScreenEvent.Render.Foreground}, which fires after the screen's own
 * background/labels/slots are drawn.
 *
 * <p>This class references client-only classes, so it is registered manually on the
 * game bus behind an {@code FMLEnvironment.getDist() == Dist.CLIENT} guard in
 * {@link ServerBalance} — it is therefore never loaded on a dedicated server.</p>
 */
public class BeaconHudRenderer {
    /** Potion slot position must match BeaconMenuMixin (menu-relative coordinates). */
    private static final int SLOT_X = 140;
    private static final int SLOT_Y = 84;
    private static final int SLOT_SIZE = 18;
    /** Opaque ARGB (alpha 0xFF) — a bare 0xRRGGBB has alpha 0x00 and renders invisible. */
    private static final int COLOR = 0xFF7ED27E;

    @SubscribeEvent
    public void onRenderForeground(ScreenEvent.Render.Foreground event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen)) {
            return;
        }
        if (!(screen.getMenu() instanceof BeaconMenuPotionAccess access)) {
            return;
        }
        GuiGraphicsExtractor g = event.getGuiGraphics();
        AbstractContainerScreenAccessor pos = (AbstractContainerScreenAccessor) (Object) screen;
        int lx = pos.serverbalance$getLeftPos();
        int ty = pos.serverbalance$getTopPos();
        Font font = Minecraft.getInstance().font;

        // 2px frame around the potion slot.
        int x0 = lx + SLOT_X - 3;
        int y0 = ty + SLOT_Y - 3;
        int x1 = lx + SLOT_X + SLOT_SIZE + 3;
        int y1 = ty + SLOT_Y + SLOT_SIZE + 3;
        g.fill(x0, y0, x1, y0 + 2, COLOR);
        g.fill(x0, y1 - 2, x1, y1, COLOR);
        g.fill(x0, y0, x0 + 2, y1, COLOR);
        g.fill(x1 - 2, y0, x1, y1, COLOR);

        // Label above the slot (centered over it).
        String label = "Зелье";
        int labelX = lx + SLOT_X + SLOT_SIZE / 2 - font.width(label) / 2;
        g.text(font, label, labelX, ty + SLOT_Y - 14, COLOR, true);

        // Remaining-time counter to the right of the slot.
        int seconds = access.serverbalance$getPotionSeconds();
        if (seconds > 0) {
            String timer = String.format("%d:%02d", seconds / 60, seconds % 60);
            g.text(font, timer, lx + SLOT_X + SLOT_SIZE + 6, ty + SLOT_Y + 5, COLOR, true);
        }
    }
}