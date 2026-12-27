package com.serverbalance.mixin;

import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Убирает ограничение наковальни на уровень («Too expensive» при стоимости &gt; 39).
 * Перехватывает запись пустого результата в слот результата наковальни: если стоимость
 * превышает 39, ванильный код сбрасывает результат в ItemStack.EMPTY. Мы пропускаем эту
 * запись, поэтому рассчитанный результат остаётся в слоте и игрок может забрать предмет
 * независимо от стоимости ремонта/зачарования.
 */
@Mixin(AnvilMenu.class)
public class AnvilCostLimitMixin {

    @Redirect(
            method = "createResultInternal",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/inventory/ResultContainer;setItem:(ILnet/minecraft/world/item/ItemStack;)V"
            )
    )
    private static void skipEmptyResult(ResultContainer container, int slot, ItemStack stack) {
        if (!stack.isEmpty()) {
            container.setItem(slot, stack);
        }
    }
}
