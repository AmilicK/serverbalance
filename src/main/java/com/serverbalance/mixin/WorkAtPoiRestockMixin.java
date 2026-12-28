package com.serverbalance.mixin;

import net.minecraft.world.entity.ai.behavior.WorkAtPoi;
import net.minecraft.world.entity.npc.villager.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Торги жителя обновляются только после выполнения дневной рутины (модуль villager_routine).
 * Перехватывает вызов Villager.restock() из WorkAtPoi.start: если условия не выполнены,
 * ресток пропускается, но звук работы и цель на станции остаются.
 */
@Mixin(WorkAtPoi.class)
public class WorkAtPoiRestockMixin {
    @Redirect(method = "start",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/npc/villager/Villager;restock()V"))
    private void redirectRestock(Villager body) {
        if (com.serverbalance.VillagerLifeGate.canRestock(body)) {
            body.restock();
        }
    }
}
