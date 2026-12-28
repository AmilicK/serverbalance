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
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Коллективная сложность (модуль {@code collective_difficulty}): общая серверная шкала угрозы.
 *
 * <p>Состояние хранится в {@code <world>/serverbalance_threat.json} (атомарная запись через temp-файл):
 * <ul>
 *   <li>{@code base_heat} (0..1) — общая шкала нагрева сервера;</li>
 *   <li>{@code global_penalty} (0..1) — краткосрочный штрафной всплеск от крупных событий;</li>
 *   <li>{@code chunk_stress} — локальный перегрев чанков ({@code dimension|x,z} → 0..1);</li>
 *   <li>{@code dragon_kills} — сколько раз убит Дракон Края (для роста его HP).</li>
 * </ul>
 * В памяти (не сохраняется): окно вклада каждого игрока за последние 60 секунд (анти-гриферский кап).
 *
 * <p>Итоговый индекс для точки: {@code WorldThreat = clamp(weight_base_heat * base_heat
 * + weight_chunk_stress * chunk_stress + weight_global_penalty * global_penalty, 0..1)}.
 */
public final class ThreatState {
    /** Метка на мобе: коллективная сложность уже применена (защита от повторного бафа). */
    public static final String TAG_APPLIED = "sb_threat_applied";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final int WINDOW_TICKS = 1200;          // 60 секунд (анти-гриферский кап)
    private static final double MIN_CHUNK_STRESS = 0.001;  // ниже этого значение чанка удаляется
    private static final int SAVE_INTERVAL_TICKS = 6000;   // автосейв раз в 5 минут
    private static final int DECAY_STEPS_PER_MIN = 12;     // остывание вызывается раз в 100 тиков

    private static ThreatState INSTANCE;

    // --- сохраняемое состояние ---
    private double baseHeat;
    private double globalPenalty;
    private final Map<String, Float> chunkStress = new LinkedHashMap<>();
    private int dragonKills;
    private int lastTier = -1;
    private long lastHeatEventTick = Long.MIN_VALUE;

    // --- только в памяти ---
    private transient Path file;
    private transient MinecraftServer server;
    private transient final Map<UUID, PlayerWindow> playerWindows = new HashMap<>();
    private transient boolean dirty;
    private transient long lastSaveTick;

    public static final class PlayerWindow {
        double gain;
        long startTick;
    }

    private ThreatState() {
    }

    // ---------------------------------------------------------------------------------------------
    // Жизненный цикл / доступ
    // ---------------------------------------------------------------------------------------------

    public static ThreatState state() {
        return INSTANCE;
    }

    private static boolean enabled() {
        return BalanceConfig.bool("collective_difficulty", "enabled");
    }

    public static void load(MinecraftServer srv) {
        ThreatState st = new ThreatState();
        st.server = srv;
        st.file = srv.getWorldPath(LevelResource.ROOT).resolve("serverbalance_threat.json");
        st.read();
        st.lastTier = tierOf(st.globalThreat());
        st.lastSaveTick = srv.getTickCount();
        INSTANCE = st;
        ServerBalance.LOGGER.info(
                "collective_difficulty: state loaded from {} (base_heat={}, global_penalty={}, chunks={}, dragon_kills={}, threat={})",
                st.file, fmt(st.baseHeat), fmt(st.globalPenalty), st.chunkStress.size(), st.dragonKills,
                fmt(st.globalThreat()));
    }

    public static void saveNow() {
        ThreatState st = INSTANCE;
        if (st != null) {
            st.write();
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Персистентность (JSON + атомарная замена файла)
    // ---------------------------------------------------------------------------------------------

    private void read() {
        if (this.file == null || !Files.exists(this.file)) {
            return;
        }
        try {
            JsonElement parsed = JsonParser.parseString(Files.readString(this.file, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) {
                return;
            }
            JsonObject root = parsed.getAsJsonObject();
            this.baseHeat = clamp(getDouble(root, "base_heat", 0.0));
            this.globalPenalty = clamp(getDouble(root, "global_penalty", 0.0));
            this.dragonKills = Math.max(0, getInt(root, "dragon_kills", 0));
            this.lastTier = getInt(root, "last_tier", -1);
            JsonElement lastEvent = root.get("last_heat_event_tick");
            this.lastHeatEventTick = lastEvent != null && lastEvent.isJsonPrimitive() ? lastEvent.getAsLong() : Long.MIN_VALUE;
            JsonElement chunks = root.get("chunk_stress");
            if (chunks != null && chunks.isJsonObject()) {
                for (Map.Entry<String, JsonElement> e : chunks.getAsJsonObject().entrySet()) {
                    try {
                        double v = e.getValue().getAsDouble();
                        if (v > MIN_CHUNK_STRESS) {
                            this.chunkStress.put(e.getKey(), (float) clamp(v));
                        }
                    } catch (RuntimeException ignored) {
                        // пропускаем битые записи
                    }
                }
            }
        } catch (Exception e) {
            ServerBalance.LOGGER.error("collective_difficulty: failed to read {}, state reset", this.file, e);
        }
    }

    private void write() {
        if (this.file == null) {
            return;
        }
        try {
            JsonObject root = new JsonObject();
            root.addProperty("base_heat", this.baseHeat);
            root.addProperty("global_penalty", this.globalPenalty);
            root.addProperty("dragon_kills", this.dragonKills);
            root.addProperty("last_tier", this.lastTier);
            root.addProperty("last_heat_event_tick", this.lastHeatEventTick);
            JsonObject chunks = new JsonObject();
            for (Map.Entry<String, Float> e : this.chunkStress.entrySet()) {
                chunks.addProperty(e.getKey(), e.getValue());
            }
            root.add("chunk_stress", chunks);

            if (this.file.getParent() != null) {
                Files.createDirectories(this.file.getParent());
            }
            Path tmp = this.file.resolveSibling(this.file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(root) + System.lineSeparator(), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, this.file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicUnsupported) {
                Files.move(tmp, this.file, StandardCopyOption.REPLACE_EXISTING);
            }
            this.dirty = false;
            if (this.server != null) {
                this.lastSaveTick = this.server.getTickCount();
            }
        } catch (IOException e) {
            ServerBalance.LOGGER.error("collective_difficulty: failed to save {}", this.file, e);
        }
    }

    private static double getDouble(JsonObject o, String key, double def) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsDouble() : def;
    }

    private static int getInt(JsonObject o, String key, int def) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsInt() : def;
    }

    // ---------------------------------------------------------------------------------------------
    // Вычисление угрозы
    // ---------------------------------------------------------------------------------------------

    public static double clamp(double v) {
        return v < 0.0 ? 0.0 : (v > 1.0 ? 1.0 : v);
    }

    public static double clampF(double v) {
        return v < 0.0f ? 0.0 : (v > 1.0 ? 1.0 : v);
    }

    private static String chunkKey(ServerLevel level, ChunkPos pos) {
        Identifier dim = level.dimension().identifier();
        return dim + "|" + pos.x() + "," + pos.z();
    }

    public double chunkStressAt(ServerLevel level, ChunkPos pos) {
        return this.chunkStress.getOrDefault(chunkKey(level, pos), 0.0f);
    }

    public double chunkStressMax() {
        double max = 0.0;
        for (float v : this.chunkStress.values()) {
            if (v > max) {
                max = v;
            }
        }
        return max;
    }

    public double chunkStressAvg() {
        if (this.chunkStress.isEmpty()) {
            return 0.0;
        }
        double sum = 0.0;
        for (float v : this.chunkStress.values()) {
            sum += v;
        }
        return sum / this.chunkStress.size();
    }

    /** Мировой индекс угрозы в точке (чанк конкретного измерения). */
    public double threatAt(ServerLevel level, ChunkPos pos) {
        double wb = BalanceConfig.dbl("collective_difficulty", "weight_base_heat");
        double wc = BalanceConfig.dbl("collective_difficulty", "weight_chunk_stress");
        double wp = BalanceConfig.dbl("collective_difficulty", "weight_global_penalty");
        return clamp(wb * this.baseHeat + wc * this.chunkStressAt(level, pos) + wp * this.globalPenalty);
    }

    /** Общий индекс угрозы сервера (для тира/уведомлений): средний перегрев чанков. */
    public double globalThreat() {
        double wb = BalanceConfig.dbl("collective_difficulty", "weight_base_heat");
        double wc = BalanceConfig.dbl("collective_difficulty", "weight_chunk_stress");
        double wp = BalanceConfig.dbl("collective_difficulty", "weight_global_penalty");
        return clamp(wb * this.baseHeat + wc * this.chunkStressAvg() + wp * this.globalPenalty);
    }

    public static int tierOf(double threat) {
        if (threat >= 0.85) {
            return 3;
        }
        if (threat >= 0.60) {
            return 2;
        }
        if (threat >= 0.30) {
            return 1;
        }
        return 0;
    }

    // ---------------------------------------------------------------------------------------------
    // Геттеры состояния
    // ---------------------------------------------------------------------------------------------

    public double baseHeat() {
        return this.baseHeat;
    }

    public double globalPenalty() {
        return this.globalPenalty;
    }

    public int dragonKills() {
        return this.dragonKills;
    }

    public int lastTier() {
        return this.lastTier;
    }

    public int chunkCount() {
        return this.chunkStress.size();
    }

    public Map<String, Float> chunkStressView() {
        return java.util.Collections.unmodifiableMap(this.chunkStress);
    }

    // ---------------------------------------------------------------------------------------------
    // Рост угрозы (триггеры)
    // ---------------------------------------------------------------------------------------------

    private long gameTime() {
        return this.server == null ? 0L : this.server.overworld().getGameTime();
    }

    /**
     * Добавляет нагрев в base_heat от имени игрока. Действует анти-гриферский кап:
     * за 60 секунд один игрок может добавить не больше max_player_gain_per_min;
     * излишек уходит только в chunk_stress его чанка.
     */
    public void addHeatByPlayer(ServerPlayer player, double amount) {
        if (amount <= 0.0) {
            return;
        }
        long now = this.gameTime();
        double cap = BalanceConfig.dbl("collective_difficulty", "max_player_gain_per_min");
        PlayerWindow w = this.playerWindows.computeIfAbsent(player.getUUID(), id -> new PlayerWindow());
        if (now - w.startTick >= WINDOW_TICKS) {
            w.startTick = now;
            w.gain = 0.0;
        }
        double allowed = Math.max(0.0, cap - w.gain);
        double applied = Math.min(amount, allowed);
        if (applied > 0.0) {
            this.baseHeat = clamp(this.baseHeat + applied);
            w.gain += applied;
        }
        double rest = amount - applied;
        if (rest > 0.0 && player.level() instanceof ServerLevel sl) {
            this.addChunkStress(sl, player.chunkPosition(), rest);
        }
        this.lastHeatEventTick = now;
        this.dirty = true;
    }

    public void addPenalty(double amount) {
        if (amount <= 0.0) {
            return;
        }
        this.globalPenalty = clamp(this.globalPenalty + amount);
        this.lastHeatEventTick = this.gameTime();
        this.dirty = true;
    }

    public void addChunkStress(ServerLevel level, ChunkPos pos, double amount) {
        if (amount <= 0.0) {
            return;
        }
        String key = chunkKey(level, pos);
        float old = this.chunkStress.getOrDefault(key, 0.0f);
        this.chunkStress.put(key, (float) clamp(old + amount));
        this.dirty = true;
    }

    // ---------------------------------------------------------------------------------------------
    // Триггеры (вызываются из событий и хуков существующих модулей)
    // ---------------------------------------------------------------------------------------------

    public static void onPlayerDeath(ServerPlayer player, boolean totemOnCooldown) {
        ThreatState st = INSTANCE;
        if (st == null || !enabled()) {
            return;
        }
        double gain = BalanceConfig.dbl("collective_difficulty", "death_heat_gain");
        if (totemOnCooldown) {
            gain *= BalanceConfig.dbl("collective_difficulty", "totem_cooldown_death_multiplier");
        }
        st.addHeatByPlayer(player, gain);
        st.checkTier(player);
    }

    public static void onTotemBurn(ServerPlayer player) {
        ThreatState st = INSTANCE;
        if (st == null || !enabled()) {
            return;
        }
        double penalty = BalanceConfig.dbl("collective_difficulty", "totem_burn_penalty");
        st.addHeatByPlayer(player, penalty);
        st.addPenalty(penalty);
        st.checkTier(player);
    }

    public static void onOverdose(ServerPlayer player) {
        ThreatState st = INSTANCE;
        if (st == null || !enabled()) {
            return;
        }
        st.addHeatByPlayer(player, BalanceConfig.dbl("collective_difficulty", "overdose_penalty"));
        st.checkTier(player);
    }

    public static void onVoidEscape(ServerPlayer player) {
        ThreatState st = INSTANCE;
        if (st == null || !enabled()) {
            return;
        }
        st.addHeatByPlayer(player, BalanceConfig.dbl("collective_difficulty", "void_escape_penalty"));
        st.checkTier(player);
    }

    public static void onMobKill(ServerPlayer killer, net.minecraft.world.entity.LivingEntity victim, ServerLevel level) {
        ThreatState st = INSTANCE;
        if (st == null || !enabled()) {
            return;
        }
        st.addHeatByPlayer(killer, BalanceConfig.dbl("collective_difficulty", "kill_heat_gain"));
        st.addChunkStress(level, victim.chunkPosition(), BalanceConfig.dbl("collective_difficulty", "kill_chunk_stress_gain"));
        st.checkTier(killer);
    }

    /** Убийство Дракона Края: «откуп» — сервер остывает, а следующий дракон получает +50% HP. */
    public static void onDragonKill(ServerPlayer killer) {
        ThreatState st = INSTANCE;
        if (st == null) {
            return;
        }
        st.dragonKills++;
        double cool = BalanceConfig.dbl("collective_difficulty", "cool_amount");
        if (enabled() && BalanceConfig.bool("collective_difficulty", "dragon_cool_enabled")) {
            st.cool(cool);
        }
        st.checkTier(killer);
        st.write();
        if (st.server != null && BalanceConfig.bool("collective_difficulty", "announce_spikes")) {
            double nextHp = st.dragonMaxHealth();
            Component msg = Component.translatable("bal.threat.dragon_killed",
                    fmt(cool), st.dragonKills, Math.round(nextHp))
                    .withStyle(ChatFormatting.GOLD);
            st.server.getPlayerList().broadcastSystemMessage(msg, false);
        }
    }

    /** Ручное/ритуальное остывание base_heat; при обнулении сбрасывает global_penalty. */
    public void cool(double amount) {
        if (amount <= 0.0) {
            return;
        }
        this.baseHeat = clamp(this.baseHeat - amount);
        if (this.baseHeat <= 0.0) {
            this.globalPenalty = 0.0;
        } else {
            this.globalPenalty = clamp(this.globalPenalty - amount * 0.5);
        }
        this.lastHeatEventTick = this.gameTime();
        this.dirty = true;
    }

    public static boolean coolByAmount(double amount) {
        ThreatState st = INSTANCE;
        if (st == null) {
            return false;
        }
        st.cool(amount);
        st.checkTier(null);
        st.write();
        return true;
    }

    // ---------------------------------------------------------------------------------------------
    // Остывание / тик
    // ---------------------------------------------------------------------------------------------

    /** Вызывается раз в 100 тиков: плавное остывание и очистка протухших окон игроков. */
    public static void tick(MinecraftServer srv) {
        ThreatState st = INSTANCE;
        if (st == null) {
            return;
        }
        if (enabled()) {
            st.decay();
            st.expireWindows();
            int quietMin = BalanceConfig.integer("collective_difficulty", "quiet_window_minutes");
            if (quietMin > 0 && st.lastHeatEventTick != Long.MIN_VALUE) {
                long now = st.gameTime();
                if (now - st.lastHeatEventTick >= quietMin * 1200L) {
                    st.cool(BalanceConfig.dbl("collective_difficulty", "cool_amount"));
                    st.lastHeatEventTick = now;
                }
            }
            st.checkTier(null);
            if (srv.getTickCount() - st.lastSaveTick >= SAVE_INTERVAL_TICKS) {
                st.write();
            }
        }
    }

    private void decay() {
        double heatStep = BalanceConfig.dbl("collective_difficulty", "heat_decay_per_min") / DECAY_STEPS_PER_MIN;
        double penStep = BalanceConfig.dbl("collective_difficulty", "penalty_decay_per_min") / DECAY_STEPS_PER_MIN;
        double chunkStep = BalanceConfig.dbl("collective_difficulty", "chunk_stress_decay_per_min") / DECAY_STEPS_PER_MIN;
        this.baseHeat = clamp(this.baseHeat - heatStep);
        this.globalPenalty = clamp(this.globalPenalty - penStep);
        if (chunkStep > 0.0) {
            Iterator<Map.Entry<String, Float>> it = this.chunkStress.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<String, Float> e = it.next();
                double nv = e.getValue() - chunkStep;
                if (nv <= MIN_CHUNK_STRESS) {
                    it.remove();
                } else {
                    e.setValue((float) nv);
                }
            }
        }
        this.dirty = true;
    }

    private void expireWindows() {
        long now = this.gameTime();
        this.playerWindows.entrySet().removeIf(e -> now - e.getValue().startTick >= WINDOW_TICKS);
    }

    public Map<UUID, PlayerWindow> playerWindowsView() {
        return java.util.Collections.unmodifiableMap(this.playerWindows);
    }

    // ---------------------------------------------------------------------------------------------
    // Тиры / уведомления
    // ---------------------------------------------------------------------------------------------

    public void checkTier(ServerPlayer culprit) {
        double threat = this.globalThreat();
        int tier = tierOf(threat);
        if (tier == this.lastTier) {
            return;
        }
        int old = this.lastTier;
        this.lastTier = tier;
        this.dirty = true;
        if (!BalanceConfig.bool("collective_difficulty", "announce_spikes") || this.server == null) {
            return;
        }
        if (old >= 0 && tier > old) {
            boolean anonymous = BalanceConfig.bool("collective_difficulty", "anonymous_blame") || culprit == null;
            net.minecraft.network.chat.MutableComponent msg = anonymous
                    ? Component.translatable("bal.threat.tier_up_anon", tier, fmt(threat))
                    : Component.translatable("bal.threat.tier_up", culprit.getScoreboardName(), tier, fmt(threat));
            this.server.getPlayerList().broadcastSystemMessage(msg.withStyle(ChatFormatting.DARK_RED), false);
        } else if (old >= 0 && tier < old) {
            net.minecraft.network.chat.MutableComponent msg = Component.translatable("bal.threat.tier_down", tier, fmt(threat));
            this.server.getPlayerList().broadcastSystemMessage(msg.withStyle(ChatFormatting.GREEN), false);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Новый игрок / дракон
    // ---------------------------------------------------------------------------------------------

    /** новичок = недавно возродился (5 минут) или слабая броня (< 8 очков). */
    public static boolean isNewbie(ServerPlayer player) {
        long now = player.level().getGameTime();
        long respawnedAt = ServerBalance.PlayerState.of(player).lastRespawnAt;
        if (respawnedAt != Long.MIN_VALUE && now - respawnedAt < 6000L) {
            return true;
        }
        return player.getArmorValue() < 8;
    }

    public double dragonMaxHealth() {
        double growth = Math.max(1.0, BalanceConfig.dbl("collective_difficulty", "dragon_hp_growth"));
        double hp = 200.0 * Math.pow(growth, Math.max(0, this.dragonKills));
        return Math.min(hp, 1.0E9);
    }

    // ---------------------------------------------------------------------------------------------
    // Форматирование
    // ---------------------------------------------------------------------------------------------

    public static String fmt(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }
}
