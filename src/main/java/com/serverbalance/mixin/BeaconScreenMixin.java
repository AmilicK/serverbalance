package com.serverbalance.mixin;

import com.serverbalance.beacon.BeaconMenuPotionAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.BeaconScreen;
import net.minecraft.world.inventory.BeaconMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draws a small HUD in the beacon GUI: a highlighted frame around the potion slot,
 * a "Зелье" label above it and the remaining-time counter to the right.
 *
 * <p>Note: {@code extractLabels} runs inside a {@code translate(leftPos, topPos)} matrix,
 * so all coordinates here are relative to the top-left corner of the screen.</p>
 */
@Mixin(BeaconScreen.class)
public abstract class BeaconScreenMixin {
    // Potion slot position must match BeaconMenuMixin (relative coordinates).
    private static final int SLOT_X = 140;
    private static final int SLOT_Y = 84;
    private static final int SLOT_SIZE = 18;
    /** Opaque ARGB (alpha 0xFF) — a bare 0xRRGGBB has alpha 0x00 and renders invisible. */
    private static final int COLOR = 0xFF7ED27E;

    @Inject(method = "extractLabels", at = @At("TAIL"))
    private void serverbalance$renderPotionHud(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        BeaconMenu menu = ((BeaconScreen) (Object) this).getMenu();
        if (!(menu instanceof BeaconMenuPotionAccess access)) {
            return;
        }
        Font font = Minecraft.getInstance().font;

        // Frame around the potion slot (1px border, 2px margin).
        int x0 = SLOT_X - 2;
        int y0 = SLOT_Y - 2;
        int x1 = SLOT_X + SLOT_SIZE + 2;
        int y1 = SLOT_Y + SLOT_SIZE + 2;
        graphics.fill(x0, y0, x1, y0 + 1, COLOR);
        graphics.fill(x0, y1 - 1, x1, y1, COLOR);
        graphics.fill(x0, y0, x0 + 1, y1, COLOR);
        graphics.fill(x1 - 1, y0, x1, y1, COLOR);

        // Label above the slot.
        graphics.text(font, "Зелье", SLOT_X, SLOT_Y - 12, COLOR, true);

        // Remaining-time counter to the right of the slot.
        int seconds = access.serverbalance$getPotionSeconds();
        if (seconds > 0) {
            int minutes = seconds / 60;
            int secs = seconds % 60;
            String text = String.format("%d:%02d", minutes, secs);
            graphics.text(font, text, x1 + 4, SLOT_Y + 5, COLOR, true);
        }
    }
}