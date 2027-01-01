package com.serverbalance;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** Elytra penalties: wetness in rain, post-flight fatigue, rocket cooldown, thunderstorm lightning. */
public class ElytraEvents {

    @SubscribeEvent
    public void onPlayerTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (player.level().isClientSide() || !(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        ServerBalance.PlayerState state = ServerBalance.PlayerState.of(player);
        if (!BalanceConfig.bool("elytra", "enabled")) {
            state.elytraFlightTicks = 0;
            state.elytraRainTicks = 0;
            state.wasGliding = false;
            return;
        }
        ServerLevel level = serverPlayer.level();
        boolean gliding = player.isFallFlying();

        if (gliding) {
            state.elytraFlightTicks++;
            state.wasGliding = true;

            BlockPos pos = BlockPos.containing(player.position());
            boolean openSky = hasOpenSky(level, pos);
            boolean raining = openSky && level.isRainingAt(pos);
            boolean wet = raining;
            if (wet) {
                state.elytraRainTicks++;
                if (state.elytraRainTicks % 20 == 0) {
                    int damage = BalanceConfig.integer("elytra", "rain_damage");
                    ItemStack chest = player.getItemBySlot(EquipmentSlot.CHEST);
                    if (damage > 0 && chest.is(Items.ELYTRA) && chest.isDamageableItem()) {
                        chest.hurtAndBreak(damage, level, serverPlayer, broken -> level.playSound(null,
                                player.getX(), player.getY(), player.getZ(), SoundEvents.ITEM_BREAK.value(),
                                SoundSource.PLAYERS, 0.8F, 1.0F));
                        // Звуковое уведомление: звук надевания элитры при уроне от дождя.
                        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                                SoundEvents.ARMOR_EQUIP_ELYTRA.value(), SoundSource.PLAYERS, 0.8F, 1.0F);
                    }
                }
            } else {
                state.elytraRainTicks = 0;
            }

            // Lightning check once per second while gliding in a thunderstorm.
            if (state.elytraFlightTicks % 20 == 0 && openSky && level.isThundering()
                    && level.isRainingAt(pos)) {
                double chance = BalanceConfig.dbl("elytra", "thunder_chance");
                if (chance > 0.0 && level.getRandom().nextDouble() < chance) {
                    LightningBolt bolt = EntityTypes.LIGHTNING_BOLT.create(level, EntitySpawnReason.TRIGGERED);
                    if (bolt != null) {
                        bolt.snapTo(player.position());
                        bolt.setCause(serverPlayer);
                        level.addFreshEntity(bolt);
                    }
                    player.sendOverlayMessage(Component.translatable("bal.elytra.storm")
                            .withStyle(ChatFormatting.YELLOW));
                }
            }
        } else {
            if (state.wasGliding) {
                int threshold = BalanceConfig.integer("elytra", "fatigue_threshold_ticks");
                if (threshold > 0 && state.elytraFlightTicks >= threshold) {
                    int duration = BalanceConfig.integer("elytra", "fatigue_duration_ticks");
                    if (duration > 0 && !player.isCreative()) {
                        player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, duration,
                                BalanceConfig.integer("elytra", "fatigue_slowness_amp"), false, true, true));
                        player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, duration,
                                BalanceConfig.integer("elytra", "fatigue_weakness_amp"), false, true, true));
                    }
                    double exhaustion = BalanceConfig.dbl("elytra", "fatigue_exhaustion");
                    if (exhaustion > 0.0) {
                        player.getFoodData().addExhaustion((float) exhaustion);
                    }
                    player.sendOverlayMessage(Component.translatable("bal.elytra.fatigue")
                            .withStyle(ChatFormatting.GRAY));
                }
            }
            state.elytraFlightTicks = 0;
            state.elytraRainTicks = 0;
            state.wasGliding = false;
        }
    }

    @SubscribeEvent
    public void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (!BalanceConfig.bool("elytra", "enabled") || event.getEntity().level().isClientSide()) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player) || !player.isFallFlying()) {
            return;
        }
        ItemStack stack = event.getItemStack();
        if (!stack.is(Items.FIREWORK_ROCKET)) {
            return;
        }
        int cooldownTicks = BalanceConfig.integer("elytra", "rocket_cooldown_ticks");
        if (cooldownTicks <= 0) {
            return;
        }
        if (player.getCooldowns().isOnCooldown(stack)) {
            event.setCanceled(true);
            player.sendOverlayMessage(Component.translatable("bal.elytra.rocket")
                    .withStyle(ChatFormatting.RED));
        } else {
            player.getCooldowns().addCooldown(stack, cooldownTicks);
        }
    }
    /** True only when there is literally no block above the given position. */
    private static boolean hasOpenSky(ServerLevel level, BlockPos pos) {
        for (int y = pos.getY() + 1; y <= level.getMaxY(); y++) {
            if (!level.getBlockState(pos.atY(y)).isAir()) {
                return false;
            }
        }
        return true;
    }

}
