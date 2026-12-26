package com.serverbalance;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerWakeUpEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Ядро 1.0.3: сон -> галлюцинации -> провал в лиминальное измерение «Изнаначало».
 *
 * Галлюцинация: тошнота + тьма + жуткие звуки + сообщения. Пока она идёт, раз в 2 секунды
 * крутится шанс «провала» (pull_chance) — игрок оказывается в лиминальном измерении.
 * Возврат: команда /sbalance liminal return или автоматически через liminal_return_ticks.
 *
 * Измерение задаётся данными: data/serverbalance/dimension_type/liminal.json +
 * dimension/liminal.json + worldgen/biome/liminal.json (бесконечная белая равнина в тумане).
 */
public class HallucinationEvents {

    public static final ResourceKey<Level> LIMINAL = ResourceKey.create(Registries.DIMENSION,
            Identifier.fromNamespaceAndPath(ServerBalance.MODID, "liminal"));

    /** uuid -> игрок gameTime, когда галлюцинация закончится */
    private static final Map<UUID, Long> HALLUCINATION_ENDS = new HashMap<>();
    /** uuid -> игрок gameTime, когда вошёл в Изнаначало (для авто-возврата) */
    private static final Map<UUID, Long> LIMINAL_ENTERED = new HashMap<>();
    /** uuid -> {x,y,z} позиция до провала (куда возвращать) */
    private static final Map<UUID, double[]> PRE_LIMINAL_POS = new HashMap<>();
    /** uuid -> отложенное «эхо» (повтор звука через N тиков с другой высотой) */
    private static final Map<UUID, Echo> PENDING_ECHO = new HashMap<>();

    /** Отложенное эхо-событие: сыграть звук в момент игрового времени at. */
    private record Echo(long at, SoundEvent sound, float volume, float pitch) {}

    // ---------------------------------------------------------------------------------------------
    // Сон -> галлюцинация
    // ---------------------------------------------------------------------------------------------

    @SubscribeEvent
    public void onWakeUp(PlayerWakeUpEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (event.wakeImmediately()) {
            return; // прерванный сон (опасность/мешает блок) — не настоящая ночь
        }
        if (!BalanceConfig.bool("liminal", "enabled")) {
            return;
        }
        double chance = BalanceConfig.dbl("liminal", "sleep_hallucination_chance");
        if (player.getRandom().nextDouble() < chance) {
            MinecraftServer server = serverOf(player);
            if (server != null) {
                startHallucination(server, player);
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Тик галлюцинации: звуки + крутка провала; тик в Изнаначало: авто-возврат
    // ---------------------------------------------------------------------------------------------

    @SubscribeEvent
    public void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = serverOf(player);
        if (server == null) {
            return;
        }
        long now = server.overworld().getGameTime();
        UUID id = player.getUUID();

        Long endsAt = HALLUCINATION_ENDS.get(id);
        if (endsAt != null) {
            if (now >= endsAt) {
                HALLUCINATION_ENDS.remove(id);
                PENDING_ECHO.remove(id);
            } else {
                // Эхо: отложенный повтор звука (дисторшн — другая высота/громкость).
                Echo echo = PENDING_ECHO.get(id);
                if (echo != null && now >= echo.at()) {
                    PENDING_ECHO.remove(id);
                    player.playSound(echo.sound(), echo.volume(), echo.pitch());
                }
                if (now % 40L == 0L) {
                    playEerie(player);
                    double pull = BalanceConfig.dbl("liminal", "pull_chance");
                    if (player.getRandom().nextDouble() < pull) {
                        teleportToLiminal(server, player);
                        HALLUCINATION_ENDS.remove(id);
                    } else if (BalanceConfig.bool("liminal", "sounds")
                            && player.getRandom().nextFloat() < 0.6F) {
                        // Запланировать эхо через 0.4–1.4 секунды с искажённой высотой.
                        PENDING_ECHO.put(id, new Echo(now + 8 + player.getRandom().nextInt(20),
                                pickEchoSound(player.getRandom()),
                                0.35F + player.getRandom().nextFloat() * 0.35F,
                                0.3F + player.getRandom().nextFloat() * 0.5F));
                    }
                }
            }
        }

        int returnTicks = BalanceConfig.integer("liminal", "liminal_return_ticks");
        if (returnTicks > 0) {
            Long entered = LIMINAL_ENTERED.get(id);
            if (entered != null && now - entered >= returnTicks) {
                returnFromLiminal(server, player);
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Публичные действия (используются также командами)
    // ---------------------------------------------------------------------------------------------

    public static void startHallucination(MinecraftServer server, ServerPlayer player) {
        long now = server.overworld().getGameTime();
        int dur = BalanceConfig.integer("liminal", "hallucination_ticks");
        HALLUCINATION_ENDS.put(player.getUUID(), now + dur);
        if (BalanceConfig.bool("liminal", "nausea")) {
            player.addEffect(new MobEffectInstance(MobEffects.NAUSEA, dur, 0, false, false, true));
        }
        if (BalanceConfig.bool("liminal", "darkness")) {
            player.addEffect(new MobEffectInstance(MobEffects.DARKNESS, dur, 0, false, false, true));
        }
        if (BalanceConfig.bool("liminal", "visuals")) {
            // Скрытый маркер: клиент по нему рисует оверлей галлюцинации (виньетка, глитч, силуэты).
            player.addEffect(new MobEffectInstance(ServerBalance.HALLUCINATION, dur, 0, false, false, false));
        }
        PENDING_ECHO.remove(player.getUUID());
        playEerie(player);
        player.sendOverlayMessage(Component.literal("...сквозит... реальность истончилась...")
                .withStyle(ChatFormatting.DARK_PURPLE));
    }

    public static void teleportToLiminal(MinecraftServer server, ServerPlayer player) {
        ServerLevel target = server.getLevel(LIMINAL);
        if (target == null) {
            ServerBalance.LOGGER.warn("serverbalance: измерение serverbalance:liminal не найдено — провал не выполнен");
            return;
        }
        PRE_LIMINAL_POS.put(player.getUUID(), new double[] { player.getX(), player.getY(), player.getZ() });
        player.teleportTo(target, 0.5, 4.0, 0.5, Set.of(), 0.0F, 0.0F, true);
        LIMINAL_ENTERED.put(player.getUUID(), server.overworld().getGameTime());
        HALLUCINATION_ENDS.remove(player.getUUID());
        PENDING_ECHO.remove(player.getUUID());
        player.removeEffect(ServerBalance.HALLUCINATION);
        player.playSound(SoundEvents.PORTAL_TRAVEL, 1.0F, 0.5F);
        player.sendOverlayMessage(Component.literal("...ты провалился в Изнаначало...")
                .withStyle(ChatFormatting.DARK_PURPLE));
    }

    public static void returnFromLiminal(MinecraftServer server, ServerPlayer player) {
        ServerLevel target = server.overworld();
        if (target == null) {
            return;
        }
        double[] pos = PRE_LIMINAL_POS.remove(player.getUUID());
        double x, y, z;
        if (pos != null) {
            x = pos[0];
            y = pos[1];
            z = pos[2];
        } else {
            net.minecraft.core.BlockPos spawn = server.getRespawnData().pos();
            x = spawn.getX() + 0.5;
            y = spawn.getY();
            z = spawn.getZ() + 0.5;
        }
        LIMINAL_ENTERED.remove(player.getUUID());
        player.teleportTo(target, x, y, z, Set.of(), player.getYRot(), player.getXRot(), true);
        player.playSound(SoundEvents.PORTAL_TRAVEL, 1.0F, 1.0F);
        player.sendOverlayMessage(Component.literal("...ты открываешь глаза...")
                .withStyle(ChatFormatting.GRAY));
    }

    // ---------------------------------------------------------------------------------------------
    // Вспомогательное
    // ---------------------------------------------------------------------------------------------

    private static void playEerie(ServerPlayer player) {
        if (!BalanceConfig.bool("liminal", "sounds")) {
            return;
        }
        player.playSound(SoundEvents.AMBIENT_CAVE.value(), 0.8F, 0.4F);
        player.playSound(SoundEvents.WARDEN_HEARTBEAT, 1.0F, 0.7F);
    }

    private static SoundEvent pickEchoSound(RandomSource random) {
        return switch (random.nextInt(4)) {
            case 0 -> SoundEvents.AMBIENT_CAVE.value();
            case 1 -> SoundEvents.WARDEN_HEARTBEAT;
            case 2 -> SoundEvents.PLAYER_BREATH;
            default -> SoundEvents.PORTAL_AMBIENT;
        };
    }

    private static MinecraftServer serverOf(ServerPlayer player) {
        return player.level() instanceof ServerLevel level ? level.getServer() : null;
    }
}