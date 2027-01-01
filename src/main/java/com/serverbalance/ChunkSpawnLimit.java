package com.serverbalance;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

/**
 * Модуль chunk_spawn_limit: лимит убийств мобов в чанке за игровой день.
 * Если в чанке убито больше {@value #DEFAULT_KILLS_PER_DAY} мобов одного типа за сутки,
 * этот тип перестаёт спавниться в этом чанке и чанках в радиусе {@value #DEFAULT_RADIUS}
 * на {@value #DEFAULT_BLOCK_DAYS} игровых дней. При входе в такой чанк игроку шлётся
 * сообщение с названиями ограниченных мобов.
 *
 * <p>Состояние хранится в {@code <world>/serverbalance_chunk_spawn.json} (атомарная запись).
 */
public final class ChunkSpawnLimit {

    private static final int DEFAULT_KILLS_PER_DAY = 100;
    private static final int DEFAULT_BLOCK_DAYS = 3;
    private static final int DEFAULT_RADIUS = 1;
    private static final long DAY_TICKS = 24000L;
    private static final int SAVE_INTERVAL_TICKS = 6000;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    // --- конфиг ---
    private boolean enabled = true;
    private int killsPerDay = DEFAULT_KILLS_PER_DAY;
    private int blockDays = DEFAULT_BLOCK_DAYS;
    private int radius = DEFAULT_RADIUS;

    // --- состояние (в памяти) ---
    // "dim|x,z:dayNum" -> "entityTypePath" -> kill count today
    private final Map<String, Map<String, Integer>> dayKills = new LinkedHashMap<>();
    // "dim|x,z|entityTypePath" -> blocked until day (exclusive)
    private final Map<String, Long> blockedUntil = new LinkedHashMap<>();

    // --- жизненный цикл ---
    private transient Path file;
    private transient MinecraftServer server;
    private transient boolean dirty;
    private transient long lastSaveTick;

    private ChunkSpawnLimit() {
    }

    /** Переприменяет настройки из конфига к уже загруженному экземпляру (без перезапуска сервера). */
    public static void reconfigure(MinecraftServer srv) {
        ChunkSpawnLimit st = INSTANCE;
        if (st == null) {
            return;
        }
        st.enabled = BalanceConfig.bool("chunk_spawn_limit", "enabled");
        st.killsPerDay = BalanceConfig.integer("chunk_spawn_limit", "kills_per_day");
        st.blockDays = BalanceConfig.integer("chunk_spawn_limit", "block_days");
        st.radius = BalanceConfig.integer("chunk_spawn_limit", "radius_chunks");
        st.dirty = true;
        ServerBalance.LOGGER.info("chunk_spawn_limit: settings reapplied (enabled={}, kills/day={}, block_days={}, radius={})",
                st.enabled, st.killsPerDay, st.blockDays, st.radius);
    }

    public static ChunkSpawnLimit get() {
        return INSTANCE;
    }

    private static ChunkSpawnLimit INSTANCE = new ChunkSpawnLimit();

    public static void load(MinecraftServer srv, boolean enabled, int killsPerDay, int blockDays, int radius) {
        ChunkSpawnLimit st = new ChunkSpawnLimit();
        st.enabled = enabled;
        st.killsPerDay = killsPerDay;
        st.blockDays = blockDays;
        st.radius = radius;
        st.server = srv;
        st.file = srv.getWorldPath(LevelResource.ROOT).resolve("serverbalance_chunk_spawn.json");
        st.read();
        st.pruneNonHostile(srv.overworld());
        st.lastSaveTick = srv.getTickCount();
        INSTANCE = st;
        ServerBalance.LOGGER.info("chunk_spawn_limit: state loaded from {}", st.file);
    }

    public static void saveNow() {
        ChunkSpawnLimit st = INSTANCE;
        if (st != null) {
            st.write();
        }
    }

    public static void tick(MinecraftServer srv) {
        ChunkSpawnLimit st = INSTANCE;
        if (st == null || !st.enabled) {
            return;
        }
        if (st.dirty && srv.getTickCount() - st.lastSaveTick >= SAVE_INTERVAL_TICKS) {
            st.write();
        }
        long currentDay = dayNum(srv.overworld());
        st.prune(currentDay);
    }

    public boolean enabled() {
        return enabled;
    }

    // ---------------------------------------------------------------------------------------------
    // Убийства и блокировка
    // ---------------------------------------------------------------------------------------------

    /**
     * Записывает убийство моба в чанке. Если за сегодня в чанке убито больше лимита мобов
     * одного типа — тип блокируется в чанке и соседних (радиус radius) на blockDays дней.
     */
    public void recordKill(ServerLevel level, ChunkPos pos, EntityType<?> type) {
        if (!enabled) {
            return;
        }
        long currentDay = dayNum(level);
        String typePath = typePath(level, type);
        if (typePath == null) {
            return;
        }
        String dayKey = chunkKey(level, pos) + ":" + currentDay;

        Map<String, Integer> today = dayKills.computeIfAbsent(dayKey, k -> new LinkedHashMap<>());
        int count = today.merge(typePath, 1, Integer::sum);

        dirty = true; // каждая запись убийства грязнит состояние

        // Блокируем только при превышении лимита и только один раз за день.
        if (count > killsPerDay && !isBlocked(level, pos, type, currentDay)) {
            blockInRadius(level, pos, typePath, currentDay + blockDays);
            saveNow();
        }
    }

    public boolean isBlocked(ServerLevel level, ChunkPos pos, EntityType<?> type, long currentDay) {
        if (!enabled) {
            return false;
        }
        String typePath = typePath(level, type);
        if (typePath == null) {
            return false;
        }
        Long until = blockedUntil.get(chunkKey(level, pos) + "|" + typePath);
        return until != null && currentDay < until;
    }

    /**
     * Список названий типов, для которых в чанке сейчас действует блокировка (для объявления).
     */
    public List<Component> blockedTypes(ServerLevel level, ChunkPos pos, long currentDay) {
        List<Component> names = new ArrayList<>();
        if (!enabled) {
            return names;
        }
        String prefix = chunkKey(level, pos) + "|";
        for (Map.Entry<String, Long> e : blockedUntil.entrySet()) {
            if (!e.getKey().startsWith(prefix)) {
                continue;
            }
            String typePath = e.getKey().substring(prefix.length());
            if (currentDay < e.getValue()) {
                EntityType<?> type = typeByPath(level, typePath);
                if (type != null) {
                    names.add(type.getDescription().copy().withStyle(ChatFormatting.RED));
                }
            }
        }
        return names;
    }

    private void blockInRadius(ServerLevel level, ChunkPos center, String typePath, long untilDay) {
        int cx = center.x();
        int cz = center.z();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                ChunkPos p = new ChunkPos(cx + dx, cz + dz);
                blockedUntil.put(chunkKey(level, p) + "|" + typePath, untilDay);
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // helpers
    // ---------------------------------------------------------------------------------------------

    private static String typePath(ServerLevel level, EntityType<?> type) {
        try {
            Identifier key = level.registryAccess()
                    .lookupOrThrow(Registries.ENTITY_TYPE)
                    .getKey(type);
            return key.toString();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static EntityType<?> typeByPath(ServerLevel level, String path) {
        try {
            Identifier id = Identifier.parse(path);
            Holder<EntityType<?>> holder = level.registryAccess()
                    .lookupOrThrow(Registries.ENTITY_TYPE)
                    .get(id)
                    .orElse(null);
            return holder == null ? null : holder.value();
        } catch (Exception ignored) {
            return null;
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Персистентность (JSON + атомарная замена файла)
    // ---------------------------------------------------------------------------------------------

    private void read() {
        if (file == null || !Files.exists(file)) {
            return;
        }
        try {
            JsonElement parsed = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) {
                return;
            }
            JsonObject root = parsed.getAsJsonObject();
            // НЕ перезаписываем настройки из файла состояния — они берутся из конфига
            // this.killsPerDay = getInt(root, "kills_per_day", killsPerDay);
            // this.blockDays = getInt(root, "block_days", blockDays);
            // this.radius = getInt(root, "radius", radius);
            JsonElement kills = root.get("day_kills");
            if (kills != null && kills.isJsonObject()) {
                for (Map.Entry<String, JsonElement> e : kills.getAsJsonObject().entrySet()) {
                    Map<String, Integer> inner = new LinkedHashMap<>();
                    JsonElement innerEl = e.getValue();
                    if (innerEl.isJsonObject()) {
                        for (Map.Entry<String, JsonElement> ie : innerEl.getAsJsonObject().entrySet()) {
                            inner.put(ie.getKey(), ie.getValue().getAsInt());
                        }
                    }
                    dayKills.put(e.getKey(), inner);
                }
            }
            JsonElement blocked = root.get("blocked_until");
            if (blocked != null && blocked.isJsonObject()) {
                for (Map.Entry<String, JsonElement> e : blocked.getAsJsonObject().entrySet()) {
                    blockedUntil.put(e.getKey(), e.getValue().getAsLong());
                }
            }
        } catch (Exception e) {
            ServerBalance.LOGGER.error("chunk_spawn_limit: failed to read {}, state reset", file, e);
        }
    }

    private void write() {
        if (file == null) {
            return;
        }
        try {
            JsonObject root = new JsonObject();
            root.addProperty("kills_per_day", killsPerDay);
            root.addProperty("block_days", blockDays);
            root.addProperty("radius", radius);
            JsonObject kills = new JsonObject();
            for (Map.Entry<String, Map<String, Integer>> e : dayKills.entrySet()) {
                JsonObject inner = new JsonObject();
                for (Map.Entry<String, Integer> ie : e.getValue().entrySet()) {
                    inner.addProperty(ie.getKey(), ie.getValue());
                }
                kills.add(e.getKey(), inner);
            }
            root.add("day_kills", kills);
            JsonObject blocked = new JsonObject();
            for (Map.Entry<String, Long> e : blockedUntil.entrySet()) {
                blocked.addProperty(e.getKey(), e.getValue());
            }
            root.add("blocked_until", blocked);

            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(root) + System.lineSeparator(), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicUnsupported) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            dirty = false;
            if (server != null) {
                lastSaveTick = server.getTickCount();
            }
        } catch (IOException e) {
            ServerBalance.LOGGER.error("chunk_spawn_limit: failed to save {}", file, e);
        }
    }

    public void setDirty() {
        this.dirty = true;
    }

    // ---------------------------------------------------------------------------------------------
    // Очистка застаревшего состояния (чтобы карты не росли бесконечно)
    // ---------------------------------------------------------------------------------------------

    private void prune(long currentDay) {
        long removed = 0;
        // Убийства нужны только для текущего дня — старые записи дня больше не влияют на лимит.
        // Ключи вида "dim|x,z:dayNum"; защита от битых ключей.
        removed += dayKills.entrySet().removeIf(e -> {
            try {
                return Long.parseLong(e.getKey().substring(e.getKey().lastIndexOf(":") + 1)) < currentDay;
            } catch (NumberFormatException ignored) {
                return true;
            }
        }) ? 1 : 0;
        // Блокировки с истёкшим сроком больше не проверяются — удаляем.
        removed += blockedUntil.entrySet().removeIf(e -> e.getValue() <= currentDay) ? 1 : 0;
        if (removed > 0) {
            dirty = true;
        }
    }

    public static long dayNum(ServerLevel level) {
        return Math.floorDiv(level.getGameTime(), DAY_TICKS);
    }

    private static String chunkKey(ServerLevel level, ChunkPos pos) {
        Identifier dim = level.dimension().identifier();
        return dim + "|" + pos.x() + "," + pos.z();
    }

    /** Удаляет из состояния учёт и блокировки мирных (не враждебных) мобов — лимит только на враждебных. */
    private void pruneNonHostile(ServerLevel level) {
        boolean dayChanged = dayKills.entrySet().removeIf(e -> {
            e.getValue().entrySet().removeIf(entry -> !isHostile(level, entry.getKey()));
            return e.getValue().isEmpty();
        });
        boolean blockChanged = blockedUntil.entrySet().removeIf(e -> {
            String typePath = e.getKey().substring(e.getKey().lastIndexOf('|') + 1);
            return !isHostile(level, typePath);
        });
        dirty = dirty || dayChanged || blockChanged;
    }

    private static boolean isHostile(ServerLevel level, String typePath) {
        try {
            Identifier id = Identifier.parse(typePath);
            Holder<EntityType<?>> holder = level.registryAccess()
                    .lookupOrThrow(Registries.ENTITY_TYPE)
                    .get(id)
                    .orElse(null);
            return holder != null && holder.value().getCategory() == MobCategory.MONSTER;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static int getInt(JsonObject o, String key, int def) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsInt() : def;
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        saveNow();
    }
}
