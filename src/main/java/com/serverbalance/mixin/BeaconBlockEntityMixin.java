package com.serverbalance.mixin;

import com.serverbalance.BalanceConfig;
import com.serverbalance.beacon.BeaconPotionAccess;
import com.serverbalance.beacon.BeaconPotionUtil;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.Containers;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.entity.BeaconBeamOwner;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BeaconBlockEntity.class)
public abstract class BeaconBlockEntityMixin implements BeaconPotionAccess {
    @Shadow
    private int levels;
    @Shadow
    private List<BeaconBeamOwner.Section> beamSections;

    @Unique
    private ItemStack serverbalance$potionSlot = ItemStack.EMPTY;
    @Unique
    private ItemStack serverbalance$potionSource = ItemStack.EMPTY;
    @Unique
    private int serverbalance$potionTicks;

    @Override
    public ItemStack serverbalance$getPotionSlot() {
        return this.serverbalance$potionSlot;
    }

    @Override
    public void serverbalance$setPotionSlot(ItemStack stack) {
        this.serverbalance$potionSlot = stack.copy();
        ((BeaconBlockEntity) (Object) this).setChanged();
    }

    @Override
    public ItemStack serverbalance$getPotionSource() {
        return this.serverbalance$potionSource;
    }

    @Override
    public int serverbalance$getPotionTicks() {
        return this.serverbalance$potionTicks;
    }

    @Override
    public void serverbalance$confirmPotion() {
        if (!BalanceConfig.bool("beacon", "enabled")) {
            return;
        }
        // The potion is only consumed ("drunk") if the beacon pyramid is fully built.
        int minLevel = Math.max(1, BalanceConfig.integer("beacon", "min_level"));
        if (this.levels < minLevel) {
            return;
        }
        ItemStack pending = this.serverbalance$potionSlot;
        if (pending.isEmpty() || !pending.is(Items.POTION)) {
            return;
        }
        this.serverbalance$potionSource = pending.copyWithCount(1);
        this.serverbalance$potionSlot = new ItemStack(Items.GLASS_BOTTLE);
        this.serverbalance$potionTicks = Math.max(1, BalanceConfig.integer("beacon", "potion_duration_ticks"));
        ((BeaconBlockEntity) (Object) this).setChanged();
    }

    @Override
    public boolean serverbalance$startPotion(ItemStack potion) {
        if (!BalanceConfig.bool("beacon", "enabled")) {
            return false;
        }
        // Единый фильтр: только питьевые зелья без Instant Damage (покрывает воронку и прочие серверные пути).
        if (!BeaconPotionUtil.isPotion(potion)) {
            return false;
        }
        this.serverbalance$potionSource = potion.copyWithCount(1);
        this.serverbalance$potionSlot = new ItemStack(Items.GLASS_BOTTLE);
        this.serverbalance$potionTicks = Math.max(1, BalanceConfig.integer("beacon", "potion_duration_ticks"));
        ((BeaconBlockEntity) (Object) this).setChanged();
        return true;
    }

    @Override
    public void serverbalance$tickPotion(Level level, BlockPos pos) {
        if (this.serverbalance$potionSource.isEmpty() || this.serverbalance$potionTicks <= 0) {
            return;
        }
        int minLevel = Math.max(1, BalanceConfig.integer("beacon", "min_level"));
        if (this.levels < minLevel) {
            // Зелье в маяке работает только при полностью построенной пирамиде (по умолчанию 4 уровень).
            return;
        }
        PotionContents contents = this.serverbalance$potionSource.get(DataComponents.POTION_CONTENTS);
        java.util.List<MobEffectInstance> effects = new java.util.ArrayList<>();
        if (contents != null) {
            for (MobEffectInstance effect : contents.getAllEffects()) {
                effects.add(effect);
            }
        }
        if (contents == null || effects.isEmpty()) {
            this.serverbalance$potionSource = ItemStack.EMPTY;
            this.serverbalance$potionTicks = 0;
            ((BeaconBlockEntity) (Object) this).setChanged();
            return;
        }
        this.serverbalance$potionTicks--;
        if (this.serverbalance$potionTicks <= 0) {
            this.serverbalance$potionSource = ItemStack.EMPTY;
            ((BeaconBlockEntity) (Object) this).setChanged();
            return;
        }
        int pulse = Math.max(1, BalanceConfig.integer("beacon", "pulse_ticks"));
        if (level.getGameTime() % pulse != 0L) {
            return;
        }
        int duration = Math.max(100, pulse * 2);
        double range = this.levels * 10 + 10;
        AABB bb = new AABB(pos).inflate(range).expandTowards(0.0, level.getHeight(), 0.0);
        List<LivingEntity> targets = level.getEntitiesOfClass(LivingEntity.class, bb,
                entity -> entity.isAlive() && !(entity instanceof ArmorStand));
        for (MobEffectInstance effect : effects) {
            Holder<MobEffect> holder = effect.getEffect();
            MobEffectCategory category = holder.value().getCategory();
            for (LivingEntity target : targets) {
                boolean allowed = switch (category) {
                    case BENEFICIAL -> !(target instanceof Enemy);
                    case HARMFUL -> target instanceof Enemy;
                    case NEUTRAL -> true;
                };
                if (allowed) {
                    target.addEffect(new MobEffectInstance(holder, duration, effect.getAmplifier(), true, true, true));
                }
            }
        }
    }

    @Override
    public void serverbalance$dropPotion(BlockPos pos) {
        BeaconBlockEntity self = (BeaconBlockEntity) (Object) this;
        if (!this.serverbalance$potionSlot.isEmpty() && self.getLevel() != null) {
            Containers.dropItemStack(self.getLevel(), pos.getX(), pos.getY(), pos.getZ(), this.serverbalance$potionSlot.copy());
            this.serverbalance$potionSlot = ItemStack.EMPTY;
        }
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private static void serverbalance$tickPotion(Level level, BlockPos pos, BlockState state, BeaconBlockEntity entity, CallbackInfo ci) {
        ((BeaconPotionAccess) entity).serverbalance$tickPotion(level, pos);
    }

    @Inject(method = "saveAdditional", at = @At("TAIL"))
    private void serverbalance$savePotion(ValueOutput output, CallbackInfo ci) {
        output.store("ServerBalancePotionSlot", ItemStack.OPTIONAL_CODEC, this.serverbalance$potionSlot);
        output.store("ServerBalancePotionSource", ItemStack.OPTIONAL_CODEC, this.serverbalance$potionSource);
        output.putInt("ServerBalancePotionTicks", this.serverbalance$potionTicks);
    }

    @Inject(method = "loadAdditional", at = @At("TAIL"))
    private void serverbalance$loadPotion(ValueInput input, CallbackInfo ci) {
        this.serverbalance$potionSlot = input.read("ServerBalancePotionSlot", ItemStack.OPTIONAL_CODEC).orElse(ItemStack.EMPTY);
        this.serverbalance$potionSource = input.read("ServerBalancePotionSource", ItemStack.OPTIONAL_CODEC).orElse(ItemStack.EMPTY);
        this.serverbalance$potionTicks = input.read("ServerBalancePotionTicks", com.mojang.serialization.Codec.INT).orElse(0);
    }

}
