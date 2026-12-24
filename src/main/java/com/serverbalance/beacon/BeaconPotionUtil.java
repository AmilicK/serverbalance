package com.serverbalance.beacon;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;

public final class BeaconPotionUtil {
    private BeaconPotionUtil() {}

    /** Only drinkable potions are accepted by the beacon; Instant Damage potions are banned. */
    public static boolean isPotion(ItemStack stack) {
        return !stack.isEmpty() && stack.is(Items.POTION) && !hasInstantDamage(stack);
    }

    /**
     * True if the potion carries the Instant Damage effect ("Опьяняющее"/harming),
     * base or custom (brewed-in). Such potions are forbidden in the beacon slot.
     */
    public static boolean hasInstantDamage(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
        if (contents == null) {
            return false;
        }
        for (MobEffectInstance effect : contents.getAllEffects()) {
            if (effect.getEffect().is(MobEffects.INSTANT_DAMAGE)) {
                return true;
            }
        }
        return false;
    }
}