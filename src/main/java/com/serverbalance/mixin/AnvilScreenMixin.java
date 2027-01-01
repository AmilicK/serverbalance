package com.serverbalance.mixin;

import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * На экране наковальни вместо надписи «Слишком дорого» при стоимости &gt;= 40
 * всегда показывается реальная стоимость в уровнях.
 * <p>
 * Подменяет {@link Player#hasInfiniteMaterials()} в {@code AnvilScreen#extractLabels},
 * поэтому условие {@code cost >= 40 && !hasInfiniteMaterials()} никогда не срабатывает
 * и визуальная блокировка результата не включается. Реальное ограничение стоимости
 * (максимум 200 уровней) задаётся серверной частью {@link AnvilCostLimitMixin}.
 */
@Mixin(AnvilScreen.class)
public class AnvilScreenMixin {

    @Redirect(
            method = "extractLabels",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/player/LocalPlayer;hasInfiniteMaterials()Z",
                    ordinal = 0
            )
    )
    private static boolean alwaysAffordable(LocalPlayer player) {
        return true;
    }
}
