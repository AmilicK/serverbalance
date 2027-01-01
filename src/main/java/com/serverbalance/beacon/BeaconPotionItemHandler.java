package com.serverbalance.beacon;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.item.ItemStackResourceHandler;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;

/**
 * Hopper-side handler for the beacon potion slot (any side).
 *
 * <p>Контракт NeoForge Transfer: изменения, сделанные в транзакции, откатываются при abort
 * (в том числе вложенном) и применяются только при commit корня. Поэтому вставка зелья
 * выполняется в два шага:</p>
 * <ol>
 *   <li>в транзакции меняется только слот маяка (через базовые снапшоты
 *       {@link ItemStackResourceHandler} — снимок берётся ДО изменения);</li>
 *   <li>активация зелья (источник + таймер) происходит в {@link #onRootCommit}, то есть
 *       только после успешного коммита корневой транзакции. Abort не оставляет следов:
 *       ни слот, ни источник, ни таймер не меняются.</li>
 * </ol>
 *
 * <p>Зелье, которое игрок положил в слот и ещё не подтвердил кнопкой Done (pending),
 * воронкой не перезаписывается: вставка зелья отклоняется, пока в слоте лежит зелье.</p>
 */
public class BeaconPotionItemHandler extends ItemStackResourceHandler {
    private final BeaconPotionAccess beacon;

    /** Зелье, ожидающее активации в onRootCommit (экземпляр хендлера живёт в рамках одного запроса). */
    private ItemStack pendingPotion = ItemStack.EMPTY;

    public BeaconPotionItemHandler(BeaconPotionAccess beacon) {
        this.beacon = beacon;
    }

    @Override
    protected ItemStack getStack() {
        return this.beacon.serverbalance$getPotionSlot();
    }

    @Override
    protected void setStack(ItemStack stack) {
        this.beacon.serverbalance$setPotionSlot(stack);
    }

    @Override
    protected boolean isValid(ItemResource resource) {
        Item item = resource.value();
        return isPotionItem(item) || item == Items.GLASS_BOTTLE;
    }

    @Override
    protected int getCapacity(ItemResource resource) {
        return 1;
    }

    private static boolean isPotionItem(Item item) {
        return item == Items.POTION;
    }

    @Override
    public long getCapacityAsLong(int index, ItemResource resource) {
        if (index != 0) {
            return 0;
        }
        if (resource.isEmpty()) {
            return 1;
        }
        // While a glass bottle sits in the slot, keep reporting spare room so hoppers
        // still try to insert potions; insert() consumes the potion and keeps the bottle.
        if (resource.value() == Items.GLASS_BOTTLE) {
            return 2;
        }
        return isValid(resource) ? 1 : 0;
    }

    @Override
    public int insert(int index, ItemResource resource, int amount, TransactionContext transaction) {
        if (index != 0 || amount <= 0 || !isPotionItem(resource.value())) {
            return 0;
        }
        // В этой транзакции уже вставляли зелье — слот один, повторная вставка запрещена.
        if (!this.pendingPotion.isEmpty()) {
            return 0;
        }
        // Не перезаписываем зелье, ожидающее подтверждения игроком (кнопка Done).
        ItemStack current = getStack();
        if (!current.isEmpty() && current.is(Items.POTION)) {
            return 0;
        }
        if (!com.serverbalance.BalanceConfig.bool("beacon", "enabled")) {
            return 0;
        }
        ItemStack potion = resource.toStack(1);
        if (!BeaconPotionUtil.isPotion(potion)) {
            return 0;
        }
        // Снапшот слота ДО изменения — при abort база вернёт исходный стек.
        this.updateSnapshots(transaction);
        // Меняем только слот (транзакционно): pending-зелье заменяется пустой бутылкой.
        setStack(new ItemStack(Items.GLASS_BOTTLE));
        this.pendingPotion = potion;
        return 1;
    }

    @Override
    protected void revertToSnapshot(ItemStack snapshot) {
        this.pendingPotion = ItemStack.EMPTY;
        super.revertToSnapshot(snapshot);
    }

    @Override
    protected void onRootCommit(ItemStack originalState) {
        if (this.pendingPotion.isEmpty()) {
            return;
        }
        ItemStack potion = this.pendingPotion;
        this.pendingPotion = ItemStack.EMPTY;
        // Коммит корня: мгновенная активация воронкой (источник + таймер + setChanged).
        this.beacon.serverbalance$startPotion(potion);
    }
}
