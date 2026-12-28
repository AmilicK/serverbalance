package com.serverbalance.mixin;

import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Житель меняет профессию только после сна (модуль villager_routine).
 * Проблема: Vanilla AssignProfessionFromJobSite/ResetProfession/ZombieVillager cure
 * вызывают setVillagerData с новой профессией в любой момент суток.
 */
@Mixin(Villager.class)
public class VillagerProfessionGateMixin {
    @Inject(method = "setVillagerData(Lnet/minecraft/world/entity/npc/villager/VillagerData;)V",
            at = @At("HEAD"), cancellable = true)
    private void onSetVillagerData(VillagerData data, CallbackInfo ci) {
        Villager villager = (Villager) (Object) this;
        VillagerData current = villager.getVillagerData();
        if (current.profession().equals(data.profession())) {
            return;
        }
        if (!com.serverbalance.VillagerLifeGate.canChangeProfession(villager)) {
            ci.cancel();
        }
    }
}
