package com.serverbalance.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.behavior.WorkAtPoi;
import net.minecraft.world.entity.npc.villager.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Торги жителя обновляются только после выполнения дневной рутины (модуль villager_routine).
 *
 * <p>1) В самом начале {@code WorkAtPoi.start} (до проверки рестока) фиксируем факт
 * реальной работы сегодня — ванильная память LAST_WORKED_AT_POI хранит timestamp и не
 * позволяет отличить «работал сегодня» от «работал когда-то».</p>
 *
 * <p>2) Редирект вызова Villager.restock(): если условия рутины не выполнены,
 * ресток пропускается, но звук работы и цель на станции остаются.</p>
 */
@Mixin(WorkAtPoi.class)
public class WorkAtPoiRestockMixin {
    @Inject(method = "start", at = @At("HEAD"))
    private void serverbalance$markWorkedAtStart(ServerLevel level, Villager body, long gameTime, CallbackInfo ci) {
        com.serverbalance.VillagerLifeGate.markWorked(body);
    }

    @Redirect(method = "start",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/npc/villager/Villager;restock()V"))
    private void redirectRestock(Villager body) {
        if (com.serverbalance.VillagerLifeGate.canRestock(body)) {
            body.restock();
        }
    }
}
