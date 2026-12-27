package com.serverbalance;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.UUID;
import com.mojang.serialization.Codec;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/**
 * Гробница при смерти — сущность, которая появляется вместо выпадения вещей.
 * Выглядит как Стива, лежащего на полу, с именем игрока и подсветкой сквозь стены.
 * При ломании всё содержимое перекладывается в инвентарь ломающего.
 */
public class GraveEntity extends LivingEntity {

    private UUID owner;
    private static final Codec<UUID> UUID_CODEC = Codec.STRING.xmap(UUID::fromString, UUID::toString);
    private String ownerName;
    private final List<ItemStack> contents = new ArrayList<>();
    private int age;
    private int lifetime; // 0 = вечно

    public GraveEntity(EntityType<? extends LivingEntity> type, Level level) {
        super(type, level);
        setNoGravity(true);
        setHealth(20.0f);
        setCustomNameVisible(true);
    }

    @Override
    public HumanoidArm getMainArm() {
        return HumanoidArm.RIGHT;
    }

    public void setOwner(UUID owner) {
        this.owner = owner;
    }

    public void setOwnerName(String ownerName) {
        this.ownerName = ownerName;
        setCustomName(Component.literal(ownerName));
    }

    public UUID getOwner() {
        return owner;
    }

    public String getOwnerName() {
        return ownerName != null ? ownerName : (owner != null ? owner.toString() : "");
    }

    public void addItem(ItemStack stack) {
        if (!stack.isEmpty()) {
            contents.add(stack.copy());
        }
    }

    /** Выдать всё содержимое игроку и очистить гробницу. */
    public List<ItemStack> takeAll() {
        List<ItemStack> copy = new ArrayList<>(contents);
        contents.clear();
        return copy;
    }

    public void setLifetime(int ticks) {
        this.lifetime = ticks;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide()) {
            return;
        }
        age++;
        if (lifetime > 0 && age >= lifetime) {
            discard();
        }
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
        input.read("Owner", UUID_CODEC).ifPresent(this::setOwner);
        input.read("OwnerName", Codec.STRING).ifPresent(this::setOwnerName);
        input.listOrEmpty("Items", ItemStack.CODEC).stream().forEach(this::addItem);
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {
        if (owner != null) {
            output.store("Owner", UUID_CODEC, owner);
        }
        if (ownerName != null) {
            output.store("OwnerName", Codec.STRING, ownerName);
        }
        var list = output.list("Items", ItemStack.CODEC);
        contents.forEach(list::add);
    }
}
