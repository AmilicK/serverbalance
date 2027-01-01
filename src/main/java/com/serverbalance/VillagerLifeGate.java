package com.serverbalance;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Модуль villager_routine — рутина жителя перед обновлением торгов и сменой профессии.
 *
 * <p>Торги обновляются только если за текущий день житель выполнил все условия из конфига:
 * поспал, поработал на станции, прошёл более walk_min_blocks блоков, пообщался с другим
 * жителем и увидел небо. Флаги сбрасываются в начале каждого нового дня.
 * Смена профессии разрешена только если за день был сон (profession_change_after_sleep).
 *
 * <p>Состояние жителя (флаги дня) сохраняется в {@code <мир>/serverbalance_villager.json},
 * чтобы пережить перезапуск сервера.
 */
public final class VillagerLifeGate {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Map<UUID, VillagerData> STATES = new HashMap<>();
    private static Path file;
    private static MinecraftServer server;
    private static long lastSaveTick;

    public static VillagerData of(Villager villager) {
        return STATES.computeIfAbsent(villager.getUUID(), id -> new VillagerData());
    }

    public static void load(MinecraftServer srv) {
        server = srv;
        file = srv.getWorldPath(LevelResource.ROOT).resolve("serverbalance_villager.json");
        STATES.clear();
        if (file != null && Files.exists(file)) {
            try {
                JsonObject root = JsonParser.parseString(
                        Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                for (Map.Entry<String, JsonElement> e : root.entrySet()) {
                    VillagerData st = new VillagerData();
                    JsonObject o = e.getValue().getAsJsonObject();
                    st.day = o.get("day").getAsLong();
                    st.slept = o.get("slept").getAsBoolean();
                    st.worked = o.get("worked").getAsBoolean();
                    st.walked = o.get("walked").getAsBoolean();
                    st.socialized = o.get("socialized").getAsBoolean();
                    st.sky = o.get("sky").getAsBoolean();
                    st.walkDist = o.get("walk_dist").getAsDouble();
                    STATES.put(UUID.fromString(e.getKey()), st);
                }
            } catch (Exception ex) {
                ServerBalance.LOGGER.error("villager_routine: failed to read {}", file, ex);
            }
        }
        lastSaveTick = srv.getTickCount();
    }

    public static void saveNow() {
        if (file == null || STATES.isEmpty()) {
            return;
        }
        try {
            JsonObject root = new JsonObject();
            for (Map.Entry<UUID, VillagerData> e : STATES.entrySet()) {
                VillagerData st = e.getValue();
                JsonObject o = new JsonObject();
                o.addProperty("day", st.day);
                o.addProperty("slept", st.slept);
                o.addProperty("worked", st.worked);
                o.addProperty("walked", st.walked);
                o.addProperty("socialized", st.socialized);
                o.addProperty("sky", st.sky);
                o.addProperty("walk_dist", st.walkDist);
                root.add(e.getKey().toString(), o);
            }
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(root) + System.lineSeparator(), StandardCharsets.UTF_8);
            Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            lastSaveTick = server.getTickCount();
        } catch (Exception ex) {
            ServerBalance.LOGGER.error("villager_routine: failed to save {}", file, ex);
        }
    }

    /** День по игровым тикам (единая формула для записи и чтения состояния). */
    private static long dayOf(Level level) {
        return level.getGameTime() / 24000L;
    }

    /**
     * Состояние жителя с приведением дня к текущему перед любым чтением/записью:
     * флаги вчерашнего дня не учитываются при проверке рестока новым утром.
     */
    private static VillagerData stateOf(Villager villager) {
        VillagerData st = STATES.get(villager.getUUID());
        if (st == null) {
            return null;
        }
        long day = villager.level() instanceof ServerLevel sl ? dayOf(sl) : -1L;
        if (day >= 0 && st.day != day) {
            st.reset();
            st.day = day;
        }
        return st;
    }

    /** Факт реальной работы сегодня — вызывается из WorkAtPoiRestockMixin в начале WorkAtPoi.start. */
    public static void markWorked(Villager villager) {
        if (!BalanceConfig.bool("villager_routine", "enabled")
                || !(villager.level() instanceof ServerLevel level)) {
            return;
        }
        VillagerData st = of(villager);
        st.day = dayOf(level);
        st.worked = true;
    }

    /** Вызывается каждый тик для каждого жителя (из EntityTickEvent.Post). */
    public static void tick(Villager villager) {
        if (!BalanceConfig.bool("villager_routine", "enabled")) {
            return;
        }
        ServerLevel level = villager.level() instanceof ServerLevel sl ? sl : null;
        if (level == null) {
            return;
        }
        VillagerData st = of(villager);
        long day = dayOf(level);
        if (st.day != day) {
            st.reset();
            st.day = day;
        }

        // Сон записывается всегда (а не только при require_sleep): profession_change_after_sleep
        // может требовать сон независимо от ограничения рестока.
        if (villager.isSleeping()) {
            st.slept = true;
        }
        // Работа фиксируется в WorkAtPoi.start (см. markWorked) — факт поведения, а не памяти.
        if (BalanceConfig.bool("villager_routine", "require_walk") && !st.walked) {
            if (st.lastPos == net.minecraft.world.phys.Vec3.ZERO) {
                st.lastPos = villager.position();
            } else {
                double d = villager.position().distanceTo(st.lastPos);
                st.walkDist += d;
                if (st.walkDist > walkThreshold()) {
                    st.walked = true;
                }
            }
            st.lastPos = villager.position();
        }

        // Поиск соседей — дорогой запрос: пропускаем, если условие уже выполнено сегодня.
        if (BalanceConfig.bool("villager_routine", "require_social") && !st.socialized
                && level.getEntitiesOfClass(Villager.class,
                        villager.getBoundingBox().inflate(socialRadius())).size() > 1) {
            st.socialized = true;
        }
        if (BalanceConfig.bool("villager_routine", "require_sky") && !st.sky
                && level.canSeeSky(villager.blockPosition())) {
            st.sky = true;
        }
    }

    private static double walkThreshold() {
        double b = BalanceConfig.dbl("villager_routine", "walk_min_blocks");
        return b;
    }

    /** Торги можно обновить, если все включённые условия выполнены. */
    public static boolean canRestock(Villager villager) {
        if (!BalanceConfig.bool("villager_routine", "enabled")) {
            return true;
        }
        VillagerData st = stateOf(villager);
        if (st == null) {
            return false;
        }
        if (BalanceConfig.bool("villager_routine", "require_sleep") && !st.slept) {
            return false;
        }
        if (BalanceConfig.bool("villager_routine", "require_work") && !st.worked) {
            return false;
        }
        if (BalanceConfig.bool("villager_routine", "require_walk") && !st.walked) {
            return false;
        }
        if (BalanceConfig.bool("villager_routine", "require_social") && !st.socialized) {
            return false;
        }
        if (BalanceConfig.bool("villager_routine", "require_sky") && !st.sky) {
            return false;
        }
        return true;
    }

    /** Смена профессии разрешена только после сна (если включено в конфиге). */
    public static boolean canChangeProfession(Villager villager) {
        if (!BalanceConfig.bool("villager_routine", "enabled")) {
            return true;
        }
        if (!BalanceConfig.bool("villager_routine", "profession_change_after_sleep")) {
            return true;
        }
        VillagerData st = stateOf(villager);
        return st != null && st.slept;
    }

    /** Сообщить игроку, чего не хватает жителю для рестока. */
    public static Component missingReason(Villager villager, ServerPlayer player) {
        if (!BalanceConfig.bool("villager_routine", "enabled")) {
            // Диагностика честно сообщает, что рутина выключена, а не перечисляет условия.
            return Component.translatable("sbal.err.villager_routine_disabled")
                    .withStyle(ChatFormatting.GRAY);
        }
        VillagerData st = stateOf(villager);
        if (st == null) {
            return Component.translatable("bal.villager.not_ready").withStyle(ChatFormatting.RED);
        }
        // Вложенные переводы соединяем компонентами (не getString) — клиент сам
        // отрендерит их на своём языке.
        MutableComponent missing = Component.empty();
        boolean first = true;
        first = appendNeed(missing, first, BalanceConfig.bool("villager_routine", "require_sleep") && !st.slept,
                "bal.villager.need_sleep");
        first = appendNeed(missing, first, BalanceConfig.bool("villager_routine", "require_work") && !st.worked,
                "bal.villager.need_work");
        first = appendNeed(missing, first, BalanceConfig.bool("villager_routine", "require_walk") && !st.walked,
                "bal.villager.need_walk");
        first = appendNeed(missing, first, BalanceConfig.bool("villager_routine", "require_social") && !st.socialized,
                "bal.villager.need_social");
        first = appendNeed(missing, first, BalanceConfig.bool("villager_routine", "require_sky") && !st.sky,
                "bal.villager.need_sky");
        if (first) {
            return null;
        }
        return Component.translatable("bal.villager.restock_blocked", missing)
                .withStyle(ChatFormatting.RED);
    }

    private static boolean appendNeed(MutableComponent missing, boolean first, boolean needed, String key) {
        if (!needed) {
            return first;
        }
        if (!first) {
            missing.append(Component.literal("; "));
        }
        missing.append(Component.translatable(key));
        return false;
    }

    private static int socialRadius() {
        return BalanceConfig.integer("villager_routine", "social_radius");
    }

    public static final class VillagerData {
        long day;
        boolean slept;
        boolean worked;
        boolean walked;
        boolean socialized;
        boolean sky;
        net.minecraft.world.phys.Vec3 lastPos = net.minecraft.world.phys.Vec3.ZERO;
        double walkDist;

        void reset() {
            slept = false;
            worked = false;
            walked = false;
            socialized = false;
            sky = false;
            walkDist = 0.0;
            lastPos = net.minecraft.world.phys.Vec3.ZERO;
        }
    }

    /** Сохранять состояние каждые 5 минут. */
    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 6000 != 0) {
            return;
        }
        saveNow();
    }

    @SubscribeEvent
    public void onServerAboutToStart(ServerAboutToStartEvent event) {
        load(event.getServer());
    }

    @SubscribeEvent
    public void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        saveNow();
    }

    /**
     * Открытие торговли НЕ блокируется: ограничен только ресток (WorkAtPoiRestockMixin),
     * как и описано в MOD_DESCRIPTION_RU.txt. Игрок может докупить остатки предложений,
     * новые сделки житель не получит, пока не выполнит рутину.
     */
    @SubscribeEvent
    public void onEntityTick(EntityTickEvent.Post event) {
        Entity entity = event.getEntity();
        if (entity instanceof Villager villager) {
            tick(villager);
        }
    }

    /** Флаги умершего жителя больше не хранятся (и не пишутся в serverbalance_villager.json). */
    @SubscribeEvent
    public void onEntityLeaveLevel(net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof Villager villager && villager.isDeadOrDying()) {
            STATES.remove(villager.getUUID());
        }
    }

    /** При открытии торговли с жителем — сообщить игроку, чего не хватает для рестока. */
    @SubscribeEvent
    public void onInteract(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract event) {
        if (!BalanceConfig.bool("villager_routine", "enabled")) {
            return;
        }
        Entity target = event.getTarget();
        if (!(target instanceof Villager villager)) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        Component reason = missingReason(villager, player);
        if (reason == null) {
            return; // Все условия выполнены — торг открыт, ничего не пишем
        }
        player.sendSystemMessage(Component.translatable("bal.villager.trade_open", reason)
                .withStyle(ChatFormatting.RED));
        event.setCanceled(false);
    }
}
