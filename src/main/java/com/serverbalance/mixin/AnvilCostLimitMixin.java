package com.serverbalance.mixin;

import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Убирает ограничение наковальни на уровень («Too expensive» при стоимости > 39).
 *
 * <p>Перехватывает запись пустого результата в слот результата наковальни: если стоимость
 * превышает 39, ванильный код сбрасывает результат в ItemStack.EMPTY. Мы пропускаем эту
 * запись только в этом случае, поэтому остальные случаи очистки слота (несовместимые предметы
 * и т.д.) работают нормально.</p>
 *
 * <p>Примечание: перехват записи в слот происходит после того, как ванильный код уже
 * назначил {@code result = ItemStack.EMPTY}. Это означает, что предметы на входе могут быть
 * потрачены, а результат не появится. Полноценное удаление лимита требует перехвата расчёта
 * стоимости до проверки {@code cost >= 40}, что пока не реализовано.</p>
 */
@Mixin(AnvilMenu.class)
public class AnvilCostLimitMixin {

    @Redirect(
            method = "createResultInternal",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/inventory/ResultContainer;setItem(ILnet/minecraft/world/item/ItemStack;)V"
            )
    )
    private void skipEmptyResultWhenTooExpensive(ResultContainer container, int slot, ItemStack stack) {
        AnvilMenu self = (AnvilMenu) (Object) this;
        try {
            java.lang.reflect.Field costField = AnvilMenu.class.getDeclaredField("cost");
            costField.setAccessible(true);
            Object costObj = costField.get(self);
            if (costObj != null) {
                java.lang.reflect.Method getMethod = costObj.getClass().getMethod("get");
                int cost = (int) getMethod.invoke(costObj);
                if (cost >= 40 && stack.isEmpty()) {
                    return; // Пропускаем запись пустого результата при высокой стоимости
                }
            }
        } catch (Exception ignored) {
            // Если рефлексия не сработала, ведём себя как ванильно
        }
        container.setItem(slot, stack);
    }
}
