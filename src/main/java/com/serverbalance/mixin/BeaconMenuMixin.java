package com.serverbalance.mixin;

import com.serverbalance.beacon.BeaconMenuPotionAccess;
import com.serverbalance.beacon.BeaconPotionAccess;
import com.serverbalance.beacon.BeaconPotionContainer;
import com.serverbalance.beacon.BeaconPotionData;
import com.serverbalance.beacon.BeaconPotionUtil;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.BeaconMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BeaconMenu.class)
public abstract class BeaconMenuMixin extends AbstractContainerMenu implements BeaconMenuPotionAccess {
    @Unique
    private static final int SERVERBALANCE_POTION_SLOT = 37;

    protected BeaconMenuMixin(MenuType<?> menuType, int containerId) {
        super(menuType, containerId);
    }

    @Shadow
    private ContainerLevelAccess access;

    @Unique
    private BeaconPotionContainer serverbalance$potionContainer;
    @Unique
    private int serverbalance$clientPotionSeconds;

    @Inject(method = "<init>(ILnet/minecraft/world/Container;Lnet/minecraft/world/inventory/ContainerData;Lnet/minecraft/world/inventory/ContainerLevelAccess;)V", at = @At("TAIL"))
    private void serverbalance$initPotionSlot(int containerId, Container inventory, ContainerData data, ContainerLevelAccess access, CallbackInfo ci) {
        BeaconMenu self = (BeaconMenu) (Object) this;
        this.serverbalance$potionContainer = new BeaconPotionContainer(self);
        this.addSlot(new BeaconPotionContainer.PotionSlot(this.serverbalance$potionContainer, 0, 112, 110));
        this.addDataSlots(new BeaconPotionData(self));
        this.access.execute((level, pos) -> {
            if (!level.isClientSide() && level.getBlockEntity(pos) instanceof BeaconPotionAccess beacon) {
                // Сервер: слот меню — живое представление хранилища блока. Изменения
                // другим игроком или воронкой видны всем открытым меню через
                // vanilla broadcastChanges (без отдельных копий содержимого).
                this.serverbalance$potionContainer.serverbalance$bind(beacon);
            }
        });
    }

    @Override
    public int serverbalance$getPotionSeconds() {
        final int[] result = { this.serverbalance$clientPotionSeconds };
        this.access.execute((level, pos) -> {
            if (!level.isClientSide() && level.getBlockEntity(pos) instanceof BeaconPotionAccess beacon) {
                result[0] = beacon.serverbalance$getPotionTicks() / 20;
            }
        });
        return result[0];
    }

    @Override
    public void serverbalance$setClientPotionSeconds(int seconds) {
        this.serverbalance$clientPotionSeconds = seconds;
    }

    @Override
    public void serverbalance$onPotionContainerChanged(BeaconPotionContainer container) {
        this.access.execute((level, pos) -> {
            if (level.isClientSide()) {
                return;
            }
            if (level.getBlockEntity(pos) instanceof BeaconPotionAccess beacon) {
                // Store the potion as PENDING only. It is not consumed ("drunk") here —
                // that happens on the Done button via confirmPotion(), and only when the
                // pyramid is fully built.
                beacon.serverbalance$setPotionSlot(container.getItem(0).copy());
            }
        });
    }

    /**
     * The beacon's Done button sends ServerboundSetBeaconPacket, whose server handler calls
     * {@code BeaconMenu.updateEffects}. Hooking its tail is therefore the exact "Done pressed"
     * moment: activate the pending potion, but only if the pyramid reached min_level.
     */
    @Inject(method = "updateEffects", at = @At("TAIL"))
    private void serverbalance$onDoneConfirm(Optional<Holder<MobEffect>> primary, Optional<Holder<MobEffect>> secondary, CallbackInfoReturnable<Boolean> cir) {
        if (!Boolean.TRUE.equals(cir.getReturnValue())) {
            return;
        }
        this.access.execute((level, pos) -> {
            if (!level.isClientSide() && level.getBlockEntity(pos) instanceof BeaconPotionAccess beacon) {
                beacon.serverbalance$confirmPotion();
            }
        });
    }

    @Inject(method = "quickMoveStack", at = @At("HEAD"), cancellable = true)
    private void serverbalance$quickMovePotion(Player player, int slotIndex, CallbackInfoReturnable<ItemStack> cir) {
        BeaconMenu self = (BeaconMenu) (Object) this;
        if (slotIndex < 0 || slotIndex >= self.slots.size()) {
            return;
        }
        Slot slot = self.slots.get(slotIndex);
        if (slot == null || !slot.hasItem()) {
            return;
        }
        ItemStack stack = slot.getItem();
        if (slotIndex == SERVERBALANCE_POTION_SLOT) {
            ItemStack copy = stack.copy();
            if (!this.moveItemStackTo(stack, 1, 37, true)) {
                cir.setReturnValue(ItemStack.EMPTY);
                return;
            }
            if (stack.isEmpty()) {
                slot.setByPlayer(ItemStack.EMPTY);
            } else {
                slot.setChanged();
            }
            slot.onTake(player, stack);
            cir.setReturnValue(copy);
        } else if (slotIndex >= 1 && slotIndex < 37 && BeaconPotionUtil.isPotion(stack)) {
            ItemStack copy = stack.copy();
            if (this.moveItemStackTo(stack, SERVERBALANCE_POTION_SLOT, SERVERBALANCE_POTION_SLOT + 1, false)) {
                if (stack.isEmpty()) {
                    slot.setByPlayer(ItemStack.EMPTY);
                } else {
                    slot.setChanged();
                }
                slot.onTake(player, stack);
                cir.setReturnValue(copy);
            }
        }
    }
}
