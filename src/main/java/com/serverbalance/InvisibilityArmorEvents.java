package com.serverbalance;

import java.util.Optional;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Зачарование «Невидимость» на броню (serverbalance:invisibility).
 * Если на игроке полный комплект брони с этим зачарованием и он зажат Shift (приседает),
 * на него накладывается эффект Невидимости. Как только игрок встаёт или снимает хоть одну
 * часть брони — невидимость пропадает.
 */
public class InvisibilityArmorEvents {

    private static final EquipmentSlot[] ARMOR_SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };

    @SubscribeEvent
    public void onPlayerTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        if (player.level().isClientSide()) {
            return;
        }

        boolean fullSet = hasFullInvisibilityArmor(player);
        boolean sneaking = player.getPose() == Pose.CROUCHING;

        if (fullSet && sneaking) {
            if (!player.hasEffect(MobEffects.INVISIBILITY)) {
                player.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 20, 0,
                        false, false, true));
            }
        } else {
            player.removeEffect(MobEffects.INVISIBILITY);
        }
    }

    private static boolean hasFullInvisibilityArmor(Player player) {
        Optional<Holder<Enchantment>> invis = player.level().registryAccess()
                .lookupOrThrow(Registries.ENCHANTMENT)
                .get(ResourceKey.create(Registries.ENCHANTMENT,
                        Identifier.fromNamespaceAndPath(ServerBalance.MODID, "invisibility")))
                .map(holder -> (Holder<Enchantment>) holder);
        if (invis.isEmpty()) {
            return false;
        }
        Holder<Enchantment> invisHold = invis.get();

        for (EquipmentSlot slot : ARMOR_SLOTS) {
            ItemStack stack = player.getItemBySlot(slot);
            if (stack.isEmpty()) {
                return false;
            }
            ItemEnchantments enchantments = stack.get(DataComponents.ENCHANTMENTS);
            if (enchantments == null || enchantments.getLevel(invisHold) < 1) {
                return false;
            }
        }
        return true;
    }
}