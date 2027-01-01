package com.serverbalance.mixin;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.BeaconScreen;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps both payment and potion slots inside the vanilla beacon panel. */
@Mixin(BeaconScreen.class)
public abstract class BeaconScreenMixin {
    @Inject(method = "extractBackground", at = @At("TAIL"))
    private void serverbalance$drawPotionPanel(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        AbstractContainerScreenAccessor screen = (AbstractContainerScreenAccessor) (Object) this;
        int left = screen.serverbalance$getLeftPos();
        int top = screen.serverbalance$getTopPos();
        // Clear the decorative material strip, not the payment slot or buttons.
        graphics.fill(left + 8, top + 104, left + 132, top + 132, 0xFFC6C6C6);
        var materials = new net.minecraft.world.item.Item[] {
                Items.NETHERITE_INGOT, Items.EMERALD, Items.DIAMOND, Items.GOLD_INGOT, Items.IRON_INGOT
        };
        for (int i = 0; i < materials.length; i++) {
            graphics.item(new ItemStack(materials[i]), left + 10 + i * 19, top + 110);
        }
        // Vanilla recessed slot: inner coordinates match BeaconMenuMixin (112,110).
        int x = left + 111;
        int y = top + 109;
        graphics.fill(x, y, x + 18, y + 18, 0xFF8B8B8B);
        graphics.fill(x, y, x + 18, y + 1, 0xFF373737);
        graphics.fill(x, y, x + 1, y + 18, 0xFF373737);
        graphics.fill(x, y + 17, x + 18, y + 18, 0xFFFFFFFF);
        graphics.fill(x + 17, y, x + 18, y + 18, 0xFFFFFFFF);
    }
}
