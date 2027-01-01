package com.serverbalance;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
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
 * на него накладывается эффект Невидимости (короткий, обновляется пока условия выполнены).
 * Когда игрок встаёт или снимает часть брони — обновление прекращается, и эффект
 * истекает сам в течение секунды; чужой эффект (например, зелье) не снимается.
 *
 * <p>Важно: эффект накладывается и снимается только этим классом — зелье невидимости игрока
 * не трогается. Работает только на логическом сервере (регистрируется в общем блоке
 * ServerBalance, а не в клиентском).
 */
public class InvisibilityArmorEvents {

    private static final EquipmentSlot[] ARMOR_SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };

    /** Время последнего наложения нашего эффекта невидимости по UUID игрока. */
    private static final Map<UUID, Long> APPLIED_AT = new HashMap<>();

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
        long now = player.level().getGameTime();

        if (fullSet && sneaking && !player.isCreative()) {
            Long last = APPLIED_AT.get(player.getUUID());
            if (last == null || now - last > 1L) {
                player.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 20, 0,
                        true, false, true));
                APPLIED_AT.put(player.getUUID(), now);
            }
        } else {
            // Эффект НЕ снимаем принудительно: наш короткий (20 тиков) эффект истечёт
            // сам не позже секунды после вставания. Так мы не трогаем чужую
            // невидимость — например, длинный эффект от выпитого зелья.
            APPLIED_AT.remove(player.getUUID());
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
            ItemEnchantments enchantments = stack.get(net.minecraft.core.component.DataComponents.ENCHANTMENTS);
            if (enchantments == null || enchantments.getLevel(invisHold) < 1) {
                return false;
            }
        }
        return true;
    }
}
