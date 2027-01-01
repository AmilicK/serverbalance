package com.serverbalance.beacon;

import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.BeaconMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Контейнер допслота зелий в меню маяка.
 *
 * <p>На сервере ({@code bind}) контейнер — живое представление слота блока маяка:
 * чтение возвращает текущий стек из блока, запись идёт в блок. Благодаря этому
 * несколько одновременно открытых меню и воронка видят один и тот же слот, а
 * vanilla {@code broadcastChanges} синхронизирует изменения между игроками.</p>
 *
 * <p>На клиенте (без bind) это обычный локальный контейнер: в него пишет vanilla
 * синхронизация слотов, а изменения никуда не пересылаются.</p>
 */
public class BeaconPotionContainer extends SimpleContainer {
    private final BeaconMenu menu;
    private boolean silent;
    private BeaconPotionAccess beacon;

    public BeaconPotionContainer(BeaconMenu menu) {
        super(1);
        this.menu = menu;
    }

    /** Привязать контейнер к хранилищу блока (только сервер). */
    public void serverbalance$bind(BeaconPotionAccess beacon) {
        this.beacon = beacon;
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        return BeaconPotionUtil.isPotion(stack);
    }

    @Override
    public int getMaxStackSize() {
        return 1;
    }

    @Override
    public ItemStack getItem(int slot) {
        return this.beacon != null ? this.beacon.serverbalance$getPotionSlot() : super.getItem(slot);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (this.beacon != null) {
            // Пишем в хранилище блока (pending-зелье до кнопки Done).
            this.beacon.serverbalance$setPotionSlot(stack);
            return;
        }
        super.setItem(slot, stack);
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        if (this.beacon == null) {
            return super.removeItem(slot, amount);
        }
        ItemStack current = this.beacon.serverbalance$getPotionSlot();
        if (current.isEmpty() || amount <= 0) {
            return ItemStack.EMPTY;
        }
        ItemStack taken = current.split(Math.min(amount, current.getCount()));
        this.beacon.serverbalance$setPotionSlot(current);
        return taken;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        if (this.beacon == null) {
            return super.removeItemNoUpdate(slot);
        }
        ItemStack current = this.beacon.serverbalance$getPotionSlot();
        this.beacon.serverbalance$setPotionSlot(ItemStack.EMPTY);
        return current;
    }

    @Override
    public boolean isEmpty() {
        return this.beacon != null
                ? this.beacon.serverbalance$getPotionSlot().isEmpty()
                : super.isEmpty();
    }

    @Override
    public void clearContent() {
        if (this.beacon != null) {
            this.beacon.serverbalance$setPotionSlot(ItemStack.EMPTY);
            return;
        }
        super.clearContent();
    }

    @Override
    public void setChanged() {
        if (this.beacon != null) {
            // Хранилище — сам блок: setPotionSlot уже вызвал setChanged у BlockEntity.
            return;
        }
        super.setChanged();
        if (!this.silent && this.menu instanceof BeaconMenuPotionAccess access) {
            access.serverbalance$onPotionContainerChanged(this);
        }
    }

    public void setSilently(ItemStack stack) {
        this.silent = true;
        this.setItem(0, stack);
        this.silent = false;
    }

    public static class PotionSlot extends Slot {
        public PotionSlot(BeaconPotionContainer container, int slot, int x, int y) {
            super(container, slot, x, y, Slot.Section.INPUT);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return BeaconPotionUtil.isPotion(stack);
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }
    }
}
