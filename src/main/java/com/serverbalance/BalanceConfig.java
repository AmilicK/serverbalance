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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.server.MinecraftServer;

/**
 * Runtime configuration of the mod. All values are changed through /sbalance commands and are
 * stored in <world>/serverbalance.json so that every world has its own balance settings.
 */
public final class BalanceConfig {
    public enum Type { BOOL, INT, DOUBLE, STRING }

    public static final class Setting {
        public final String module;
        public final String key;
        public final Type type;
        public final Object defaultValue;
        public final double min;
        public final double max;
        public final List<String> allowed;
        public final String comment;
        private Object value;

        private Setting(String module, String key, Type type, Object defaultValue, double min, double max,
                List<String> allowed, String comment) {
            this.module = module;
            this.key = key;
            this.type = type;
            this.defaultValue = defaultValue;
            this.min = min;
            this.max = max;
            this.allowed = allowed;
            this.comment = comment;
            this.value = defaultValue;
        }

        public Object value() {
            return this.value;
        }

        public String valueString() {
            return String.valueOf(this.value);
        }

        public boolean set(String raw) {
            String text = raw == null ? "" : raw.trim();
            try {
                switch (this.type) {
                    case BOOL -> {
                        if (text.equalsIgnoreCase("true") || text.equalsIgnoreCase("on") || text.equals("1")
                                || text.equalsIgnoreCase("yes")) {
                            this.value = Boolean.TRUE;
                        } else if (text.equalsIgnoreCase("false") || text.equalsIgnoreCase("off") || text.equals("0")
                                || text.equalsIgnoreCase("no")) {
                            this.value = Boolean.FALSE;
                        } else {
                            return false;
                        }
                    }
                    case INT -> {
                        int parsed = Integer.parseInt(text);
                        if (parsed < this.min || parsed > this.max) {
                            return false;
                        }
                        this.value = parsed;
                    }
                    case DOUBLE -> {
                        double parsed = Double.parseDouble(text.replace(',', '.'));
                        if (Double.isNaN(parsed) || Double.isInfinite(parsed) || parsed < this.min || parsed > this.max) {
                            return false;
                        }
                        this.value = parsed;
                    }
                    case STRING -> {
                        String lower = text.toLowerCase(Locale.ROOT);
                        if (!this.allowed.contains(lower)) {
                            return false;
                        }
                        this.value = lower;
                    }
                }
                return true;
            } catch (NumberFormatException e) {
                return false;
            }
        }

        public void reset() {
            this.value = this.defaultValue;
        }

        public String rangeDescription() {
            return switch (this.type) {
                case BOOL -> "true|false";
                case INT -> (int) this.min + ".." + (int) this.max;
                case DOUBLE -> this.min + ".." + this.max;
                case STRING -> String.join("|", this.allowed);
            };
        }
    }

    public static final class Module {
        public final String name;
        public final String description;
        public final LinkedHashMap<String, Setting> settings = new LinkedHashMap<>();

        private Module(String name, String description) {
            this.name = name;
            this.description = description;
        }
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final LinkedHashMap<String, Module> MODULES = new LinkedHashMap<>();
    private static Path file;

    static {
        init();
    }

    private BalanceConfig() {}

    // ---------------------------------------------------------------------------------------------
    // Schema / defaults
    // ---------------------------------------------------------------------------------------------

    private static Module module(String name, String description) {
        Module m = new Module(name, description);
        MODULES.put(name, m);
        return m;
    }

    private static void bool(Module m, String key, boolean def, String comment) {
        m.settings.put(key, new Setting(m.name, key, Type.BOOL, def, 0, 1, List.of(), comment));
    }

    private static void integer(Module m, String key, int def, int min, int max, String comment) {
        m.settings.put(key, new Setting(m.name, key, Type.INT, def, min, max, List.of(), comment));
    }

    private static void dbl(Module m, String key, double def, double min, double max, String comment) {
        m.settings.put(key, new Setting(m.name, key, Type.DOUBLE, def, min, max, List.of(), comment));
    }

    private static void choice(Module m, String key, String def, List<String> allowed, String comment) {
        m.settings.put(key, new Setting(m.name, key, Type.STRING, def, 0, 0, allowed, comment));
    }

    private static void init() {
        MODULES.clear();

        Module respawn = module("respawn", "Болезнь воскрешения: случайные HP и голод после респавна");
        bool(respawn, "enabled", true, "Включить механику");
        dbl(respawn, "min_hp", 4.0, 1.0, 20.0, "Минимум HP после респавна");
        dbl(respawn, "max_hp", 12.0, 1.0, 20.0, "Максимум HP после респавна");
        integer(respawn, "min_food", 4, 0, 20, "Минимум шкалы голода");
        integer(respawn, "max_food", 12, 0, 20, "Максимум шкалы голода");
        bool(respawn, "only_on_death", true, "Не применять при возврате из Энда");

        Module wear = module("death_wear", "Износ при смерти: броня и хотбар теряют % прочности");
        bool(wear, "enabled", true, "Включить механику");
        dbl(wear, "percent", 10.0, 0.0, 100.0, "Процент прочности, который теряют предметы при смерти");
        bool(wear, "armor", true, "Изнашивать надетую броню");
        bool(wear, "hotbar", true, "Изнашивать предметы хотбара (слоты 0-8)");

        Module totem = module("totem", "Болезнь тотема: кулдаун, повторное срабатывание сжигает тотем");
        bool(totem, "enabled", true, "Включить механику");
        integer(totem, "cooldown_ticks", 12000, 0, 240000, "Кулдаун в тиках (12000 = 10 минут)");

        Module shield = module("shield", "Щиты: неполное поглощение, апгрейд, парирование");
        bool(shield, "enabled", true, "Включить механику");
        dbl(shield, "base_absorption", 0.65, 0.0, 1.0, "Доля поглощения обычного щита");
        dbl(shield, "upgraded_absorption", 0.85, 0.0, 1.0, "Доля поглощения улучшенного щита");
        integer(shield, "parry_window_ticks", 10, 0, 100, "Окно парирования после поднятия щита (10 тиков = 0.5 с)");
        dbl(shield, "parry_absorption", 1.0, 0.0, 1.0, "Доля поглощения во время парирования");
        integer(shield, "cooldown_ticks", 100, 0, 600, "Кулдаун щита после отжатия в тиках (100 = 5 секунд)");

        Module sleep = module("sleep", "Ограничение сна: броня, сытость, кулдаун, сон днём");
        bool(sleep, "enabled", true, "Включить механику");
        choice(sleep, "armor_mode", "heavy", List.of("off", "any", "heavy"),
                "Запрет сна в броне: off — нет, any — любая броня, heavy — тяжёлая (железо/цепь/алмаз/незерит)");
        integer(sleep, "hunger_cost", 4, 0, 20, "Сколько единиц голода сгорает при пробуждении");
        dbl(sleep, "saturation_cost", 2.0, 0.0, 20.0, "Сколько насыщения сгорает при пробуждении");
        integer(sleep, "cooldown_ticks", 24000, 0, 240000, "Нельзя спать чаще, чем раз в N тиков (24000 = сутки)");
        bool(sleep, "allow_day", true, "Разрешить спать днём в Обычном мире");

        Module elytra = module("elytra", "Элитры: намокание, усталость, кулдаун ракет, молния в грозу");
        bool(elytra, "enabled", true, "Включить механику");
        integer(elytra, "rain_damage", 5, 0, 100, "Урон прочности элитр в секунду под дождём (только под открытым небом)");
        integer(elytra, "fatigue_threshold_ticks", 200, 0, 24000,
                "Минимальная длительность полёта для усталости (200 = 10 с)");
        integer(elytra, "fatigue_duration_ticks", 100, 0, 12000, "Длительность дебаффов после полёта");
        integer(elytra, "fatigue_slowness_amp", 0, 0, 9, "Уровень замедления после полёта (0 = I)");
        integer(elytra, "fatigue_weakness_amp", 0, 0, 9, "Уровень слабости после полёта (0 = I)");
        dbl(elytra, "fatigue_exhaustion", 4.0, 0.0, 40.0, "Истощение при усталости после полёта");
        integer(elytra, "rocket_cooldown_ticks", 30, 0, 400, "Кулдаун фейерверков при полёте на элитрах");
        dbl(elytra, "thunder_chance", 0.005, 0.0, 1.0, "Шанс молнии в секунду при полёте в грозу");

        Module alchemy = module("alchemy", "Зельеварение: токсичность, пояс, смешивание, масла, котлы, спецэффекты");
        bool(alchemy, "enabled", true, "Включить механику");
        dbl(alchemy, "toxicity_per_potion", 25.0, 0.0, 1000.0, "Токсичность за выпитое зелье");
        dbl(alchemy, "toxicity_max", 100.0, 1.0, 1000.0, "Порог передозировки");
        dbl(alchemy, "toxicity_decay_per_second", 1.0, 0.0, 1000.0, "Сколько токсичности уходит в секунду");
        dbl(alchemy, "belt_toxicity_reduction", 0.25, 0.0, 1.0, "Снижение токсичности при надетом поясе алхимика");
        integer(alchemy, "belt_potion_use_ticks", 8, 1, 32, "Длительность питья зелья в поясе алхимика");
        bool(alchemy, "belt_quick_slot", true, "Shift+ПКМ пустой рукой — мгновенно выпить зелье из левой руки");
        bool(alchemy, "mixing_enabled", true, "Скрещивание двух зелий в варочной стойке");
        integer(alchemy, "max_mixed_effects", 6, 1, 16, "Максимум эффектов в смешанном зелье");
        bool(alchemy, "cauldron_enabled", true, "Котлы с AoE");
        dbl(alchemy, "cauldron_radius", 5.0, 0.5, 32.0, "Радиус взрыва зелья из котла");
        dbl(alchemy, "cauldron_duration_scale", 1.0, 0.05, 10.0, "Множитель длительности эффектов из котла");
        bool(alchemy, "cauldron_include_self", true, "Применять эффект и к самому игроку");
        bool(alchemy, "special_potions_enabled", true, "Зелья анти-телепорта и анти-увядания");
        integer(alchemy, "special_potion_duration_ticks", 6000, 20, 120000, "Длительность спецэффектов (6000 = 5 минут)");
        integer(alchemy, "pouch_capacity", 16, 1, 64, "Вместимость мешочка зелий (сколько зелий хранит)");
        integer(alchemy, "overdose_poison_ticks", 100, 0, 1200, "Отравление при передозировке");
        integer(alchemy, "overdose_nausea_ticks", 200, 0, 1200, "Тошнота при передозировке");
        integer(alchemy, "overdose_weakness_ticks", 200, 0, 1200, "Слабость при передозировке");
        dbl(alchemy, "overdose_damage", 4.0, 0.0, 100.0, "Урон при передозировке");
        bool(alchemy, "show_toxicity", true, "Показывать шкалу токсичности в action bar");

        Module bosses = module("bosses", "Боссы: анти-стак в бедроке, иммунитет к взрывам, запрет взрывов кроватей");
        bool(bosses, "enabled", true, "Включить механику");
        bool(bosses, "antistuck_enabled", true, "Телепортировать застрявших боссов из бедрока");
        integer(bosses, "antistuck_interval_ticks", 20, 1, 200, "Проверка застревания раз в N тиков");
        bool(bosses, "immune_explosions", true, "Боссы (Иссушитель, Дракон, Хранитель) не получают урон от взрывов");
        bool(bosses, "disable_bed_explosions", true, "Запретить взрывы кроватей и якорей возрождения");
        bool(bosses, "dragon_hurts_endermen", false, "Может ли Эндер-дракон бить эндерменов (по умолчанию нет)");

        Module beacon = module("beacon", "Маяк: допслот для зелья, зелье в радиусе действия и таймер 60 минут");
        bool(beacon, "enabled", true, "Включить механику зелья в маяке");
        integer(beacon, "min_level", 4, 1, 4, "Минимальный уровень маяка для работы зелья (4 = полностью построенная пирамида)");
        integer(beacon, "potion_duration_ticks", 72000, 20, 2400000, "Время работы зелья в тиках (72000 = 60 минут)");
        integer(beacon, "pulse_ticks", 80, 20, 400, "Интервал применения эффектов зелья (тики)");

        Module drops = module("drops", "Дроп с железного голема и свинозомби только за убийство игроком");
        bool(drops, "enabled", true, "Включить механику");
        bool(drops, "iron_golem_requires_player", true, "Железный голем не дропает ничего, если убит не игроком");
        bool(drops, "zombified_piglin_requires_player", true, "Свинозомби не дропает ничего, если убит не игроком");

        Module mending = module("mending", "Починка: снятие чар починки и зелье починки из мембраны фантома");
        bool(mending, "enabled", true, "Включить модуль (снятие чар и зелье)");
        bool(mending, "strip_from_items", true, "Снимать зачарование Починка с предметов в инвентаре/на земле");
        integer(mending, "strip_interval_ticks", 100, 20, 1200, "Интервал проверки инвентаря (тики)");
        bool(mending, "potion_enabled", true, "Разрешить зелье починки и работу эффекта");
        integer(mending, "potion_duration_ticks", 6000, 20, 120000, "Длительность эффекта зелья (6000 = 5 минут)");
        bool(mending, "repair_all_inventory", false, "Чинить весь инвентарь, а не только руки/броню");
        integer(mending, "repair_per_point", 2, 1, 64, "Сколько прочности чинит 1 очко опыта");
        bool(mending, "show_repair_feedback", false, "Показывать сообщение о восстановленной прочности");

        Module nether = module("nether", "Ад на высоте 129+: запрет стройки, 1 HP и тошнота");
        bool(nether, "enabled", true, "Включить механику");
        integer(nether, "height", 129, 0, 256, "Высота, начиная с которой действуют эффекты (в Аду)");
        bool(nether, "no_build", true, "Запретить ставить блоки выше этой высоты в Аду");
        integer(nether, "weakness_amp", 0, 0, 9, "Уровень слабости (0 = I)");
        integer(nether, "mining_fatigue_amp", 1, 0, 9, "Уровень усталости (1 = II)");
        integer(nether, "nausea_amp", 0, 0, 9, "Уровень тошноты (0 = I)");
        bool(nether, "nausea_enabled", true, "Накладывать тошноту на высоте");
        integer(nether, "clamp_hp", 1, 0, 20, "HP, до которого ограничивается игрок на высоте (0 = не ограничивать)");
        dbl(nether, "damage_per_second", 0.0, 0.0, 20.0, "Урон в секунду на высоте (0 = без урона, по умолчанию)");
        integer(nether, "effect_refresh_ticks", 40, 20, 200, "Длительность обновления эффектов в тиках");
        bool(nether, "no_portals", true, "Запретить зажигать порталы выше этой высоты в Аду");

        Module liminal = module("liminal", "Лиминальное измерение «Изнаначало»: галлюцинации после сна и провал в другой мир");
        bool(liminal, "enabled", true, "Включить механику");
        dbl(liminal, "sleep_hallucination_chance", 0.35, 0.0, 1.0, "Шанс галлюцинаций после полноценного сна (0..1)");
        integer(liminal, "hallucination_ticks", 200, 20, 1200, "Длительность галлюцинации в тиках (200 = 10 секунд)");
        dbl(liminal, "pull_chance", 0.5, 0.0, 1.0, "Шанс провалиться в Изнаначало (проверка раз в 2 секунды во время галлюцинации)");
        bool(liminal, "nausea", true, "Тошнота (покачивание экрана) во время галлюцинаций");
        bool(liminal, "darkness", true, "Тьма во время галлюцинаций");
        bool(liminal, "sounds", true, "Жуткие звуки и сердцебиение во время галлюцинаций");
        integer(liminal, "liminal_return_ticks", 0, 0, 120000, "Авто-возврат из Изнаначала через N тиков (0 = только командой)");

        Module endVoid = module("end_void", "Спасение из пустоты Края: телепорт на Y=1488 в Оверворлд, элитры ломаются");
        bool(endVoid, "enabled", true, "Включить механику");
        integer(endVoid, "rescue_y", 1488, 0, 4096, "Высота спасения в Оверворлде (Y)");

        Module grave = module("grave", "Гробница при смерти");
        bool(grave, "enabled", true, "Включить механику");
        integer(grave, "lifetime_ticks", 0, 0, 240000, "Жизнь гробницы в тиках (0 = вечно)");

        Module cd = module("collective_difficulty", "Коллективная сложность: ошибки и абузы одного игрока повышают сложность всего сервера");
        bool(cd, "enabled", true, "Включить механику");
        dbl(cd, "weight_base_heat", 0.65, 0.0, 1.0, "Вес base_heat в WorldThreat");
        dbl(cd, "weight_chunk_stress", 0.20, 0.0, 1.0, "Вес chunk_stress в WorldThreat");
        dbl(cd, "weight_global_penalty", 0.15, 0.0, 1.0, "Вес global_penalty в WorldThreat");
        dbl(cd, "heat_decay_per_min", 0.015, 0.0, 1.0, "Остывание base_heat в минуту");
        dbl(cd, "penalty_decay_per_min", 0.08, 0.0, 1.0, "Остывание global_penalty в минуту");
        dbl(cd, "chunk_stress_decay_per_min", 0.03, 0.0, 1.0, "Остывание chunk_stress в минуту");
        dbl(cd, "death_heat_gain", 0.04, 0.0, 1.0, "Нагрев за смерть игрока");
        dbl(cd, "totem_burn_penalty", 0.12, 0.0, 1.0, "Нагрев за сгорание тотема на кулдауне");
        dbl(cd, "overdose_penalty", 0.08, 0.0, 1.0, "Нагрев за передозировку зелий");
        dbl(cd, "void_escape_penalty", 0.15, 0.0, 1.0, "Нагрев за побег из пустоты Края");
        dbl(cd, "kill_heat_gain", 0.005, 0.0, 1.0, "Нагрев за убийство моба игроком");
        dbl(cd, "kill_chunk_stress_gain", 0.02, 0.0, 1.0, "Перегрев чанка за убийство моба");
        dbl(cd, "max_player_gain_per_min", 0.10, 0.0, 1.0, "Анти-гриферский кап: максимум нагрева от одного игрока в минуту (излишек — в chunk_stress)");
        dbl(cd, "max_damage_bonus_pct", 0.25, 0.0, 5.0, "Максимальная надбавка к урону мобов (доля)");
        dbl(cd, "max_health_bonus_pct", 0.30, 0.0, 5.0, "Максимальная надбавка к HP мобов (доля)");
        dbl(cd, "elite_threshold", 0.65, 0.0, 1.0, "Порог угрозы, с которого появляются элитные мобы");
        dbl(cd, "elite_base_chance", 0.12, 0.0, 1.0, "Базовый шанс элитного моба");
        dbl(cd, "newbie_dampen_factor", 0.5, 0.0, 1.0, "Множитель угрозы для новичков и только что возродившихся");
        bool(cd, "announce_spikes", true, "Объявлять в чат о смене тира угрозы");
        bool(cd, "anonymous_blame", true, "Не называть виновника при объявлении тира");
        dbl(cd, "cool_amount", 0.25, 0.0, 1.0, "Сколько base_heat снимает «откуп» (убийство Дракона или /sbalance heat cool)");
        bool(cd, "dragon_cool_enabled", true, "Убийство Дракона Края снижает нагрев сервера (откуп)");
        dbl(cd, "dragon_hp_growth", 1.5, 1.0, 5.0, "Множитель максимального HP Дракона Края за каждое убийство (1.5 = +50%)");
        dbl(cd, "totem_cooldown_death_multiplier", 1.5, 1.0, 5.0, "Множитель death_heat_gain, если смерть случилась на кулдауне тотема");
        bool(cd, "heat_cool_command", true, "Разрешить команду /sbalance heat cool <amount>");
        integer(cd, "quiet_window_minutes", 0, 0, 1440, "Окно без событий (мин), после которого base_heat снижается на cool_amount (0 = выкл)");

        Module tm = module("torch_mobs", "Мобы и факелы: зомби, скелеты, криперы тянутся к факелам; зомби ломает один факел за жизнь");
        bool(tm, "enabled", true, "Включить механику");
        dbl(tm, "torch_seek_radius", 16.0, 4.0, 64.0, "Радиус поиска факела в блоках");
        dbl(tm, "torch_seek_chance", 0.5, 0.0, 1.0, "Шанс, что конкретный моб тянется к факелам");
        integer(tm, "torch_seek_vertical", 3, 1, 8, "Вертикальный охват поиска в блоках");
        integer(tm, "tick_period_ticks", 40, 5, 400, "Период проверки поведения моба в тиках");
        dbl(tm, "zombie_break_chance", 0.25, 0.0, 1.0, "Шанс, что зомби способен ломать факелы");
        dbl(tm, "zombie_break_radius", 2.0, 0.0, 6.0, "Радиус разлома факела («в упор»)");
        integer(tm, "player_check_radius", 8, 0, 32, "Радиус проверки близости игрока (зомби не ломает факел, если игрок рядом)");
        integer(tm, "break_period_ticks", 20, 5, 200, "Период попытки разлома факела зомби в тиках");

        Module bc = module("block_cheese", "Анти-чиз: моб отступает, если игрок бьёт его с возвышенности или через узкий зазор");
        bool(bc, "enabled", true, "Включить механику");
        bool(bc, "elevation", true, "Триггер: игрок стоит выше моба (столб, яма)");
        dbl(bc, "height_diff", 2.0, 0.5, 8.0, "Минимальная разница высот (блоки) для триггера «с возвышенности»");
        bool(bc, "narrow_gap", true, "Триггер: удар через узкий зазор/преграду (прямая видимость перекрыта)");
        integer(bc, "retreat_ticks", 100, 20, 600, "Сколько тиков моб отступает (запас на случай, если игрок навсегда остался в недосягаемом месте)");
        dbl(bc, "retreat_distance", 10.0, 2.0, 32.0, "Дистанция отступления от игрока (блоки)");
        dbl(bc, "retreat_speed", 1.3, 0.5, 3.0, "Скорость отступления");
        dbl(bc, "reach_above", 1.5, 0.0, 8.0, "Насколько высоко над собой эндермен и железный голем могут достать игрока (блоки)");
        bool(bc, "enderman_water_avoid", true, "Эндермен не подходит к воде и не телепортируется в неё, если игрок в воде");

        Module vr = module("villager_routine", "Рутина жителя: торги обновляются после сна, работы, прогулки, общения и неба; профессия меняется только после сна");
        bool(vr, "enabled", true, "Включить механику");
        bool(vr, "require_sleep", true, "Требуется сон перед рестоком");
        bool(vr, "require_work", true, "Требуется работа на станции");
        bool(vr, "require_walk", true, "Требуется прогулка более N блоков");
        dbl(vr, "walk_min_blocks", 5.0, 1.0, 100.0, "Минимум блоков для прогулки");
        bool(vr, "require_social", true, "Требуется общение с другими жителями");
        integer(vr, "social_radius", 8, 2, 32, "Радиус общения с жителями (блоки)");
        bool(vr, "require_sky", true, "Требуется видеть небо");
        bool(vr, "profession_change_after_sleep", true, "Смена профессии только после сна");

        Module ps = module("poor_sleep", "Некачественный сон: кровать под открытым небом или в темноте не засчитывается как сон");
        bool(ps, "enabled", true, "Включить механику");
        integer(ps, "light_threshold", 7, 0, 15, "Минимальный уровень света у кровати для качественного сна");

        Module rc = module("ricochet", "Зачарование «Рикошет» на арбалет: стрела вылетает в ближайшую сущность после попадания");
        bool(rc, "enabled", true, "Включить механику");
        dbl(rc, "damage_decay_pct", 15.0, 0.0, 100.0, "Уменьшение урона каждой следующей цели в процентах");
        dbl(rc, "base_damage", 6.0, 0.0, 50.0, "Урон первого попадания стрелы с рикошетом до учёта брони");

        Module pcg = module("pearl_clip_guard", "Защита от клипа эндер-жемчугом: отмена телепорта в тесный зазор или вплотную к двери/люку/полублоку");
        bool(pcg, "enabled", true, "Включить механику");
        dbl(pcg, "micro_damage", 1.0, 0.0, 10.0, "Микро-урон при отмене телепорта (очки здоровья)");
        bool(pcg, "block_tight_gap", true, "Отменять телепорт в тесном зазоре (окруженный стенами с 3+ сторон)");
        bool(pcg, "block_adjacent_special", true, "Отменять телепорт вплотную к закрытой двери, люку или полублоку");
        bool(pcg, "relocate_enabled", true, "Искать ближайшую безопасную точку для телепорта около места приземления вместо отмены");
        dbl(pcg, "relocate_radius", 2.0, 0.5, 8.0, "Радиус поиска безопасной точки телепорта около места приземления (блоки)");

        Module la = module("lava_air", "Запас лёгких под лавой: как и под водой тратится воздух при нахождении в лаве");
        bool(la, "enabled", true, "Включить механику");
        bool(la, "players_only", true, "Только для игроков (не для мобов)");
        integer(la, "tick_interval", 1, 1, 100, "Тратить воздух раз в N тиков пока в лаве (1 = каждый тик)");

        Module rt = module("riptide_exhaustion", "Усталость от рывка трезубца (Тягун): каждый рывок тратит сытость и накладывает короткую паузу перед следующим");
        bool(rt, "enabled", true, "Включить механику");
        dbl(rt, "hunger_cost", 4.0, 0.0, 40.0, "Потребление истощения голода за один рывок трезубца (очки истощения)");
        integer(rt, "cooldown_ticks", 10, 0, 300, "Минимальная пауза между рывками трезубца в тиках (20 = 1 секунда)");

        Module cs = module("chunk_spawn_limit", "Лимит спавна мобов в чанке: если за день убито >100 мобов одного типа, они перестают спавниться в чанке и соседних на 3 дня");
        bool(cs, "enabled", true, "Включить механику");
        integer(cs, "kills_per_day", 100, 1, 10000, "Сколько мобов одного типа можно убить в чанке за игровой день до блокировки");
        integer(cs, "block_days", 3, 1, 30, "На сколько игровых дней блокируется спавн типа после превышения лимита");
        integer(cs, "radius_chunks", 1, 1, 5, "Радиус блокировки вокруг чанка, в чанках (1 = чанк + 8 соседних)");

        Module cr = module("crowd", "Теснота: если в одном блоке больше 4 мобов, лут выпадает с шансом 10%, дружелюбные не размножаются, курицы не несут яйца");
        bool(cr, "enabled", true, "Включить механику");
        integer(cr, "max_per_block", 4, 1, 100, "Сколько мобов в одном блоке считается теснотой (больше этого числа)");
        bool(cr, "loot_chance", true, "Лут с мобов в тесноте выпадает с шансом loot_chance_pct");
        dbl(cr, "loot_chance_pct", 10.0, 0.0, 100.0, "Шанс выпадения лута с моба в тесноте (процент)");
        bool(cr, "stop_breeding", true, "Дружелюбные мобы не могут размножаться в тесноте");
        bool(cr, "chicken_eggs", true, "Курицы не несут яйца в тесноте");

        Module vpc = module("villager_poi_cleanup", "Очистка зависших привязок жителей (кровать/рабочее место)");
        bool(vpc, "enabled", true, "Включить механику");
        integer(vpc, "interval_ticks", 4800, 100, 144000, "Период проверки привязок в тиках (4800 = 4 игровых минуты)");
        integer(vpc, "radius_blocks", 64, 8, 512, "Радиус, внутри которого привязка считается актуальной (блоки)");
        bool(vpc, "clear_home", true, "Стирать привязку кровати (HOME), если она недостижима");
        bool(vpc, "clear_job", true, "Стирать привязку рабочего места (JOB_SITE), если оно недостижимо");

        Module gbr = module("ghost_block_resync", "Синхронизация блоков после отмены ломания (фикс призрачных блоков)");
        bool(gbr, "enabled", true, "Включить механику");
        integer(gbr, "radius_blocks", 48, 8, 256, "Радиус уведомления игроков о синхронизации блока (блоки)");
        bool(gbr, "notify_breaker", true, "Присылать обновление игроку, который ломал блок");
        bool(gbr, "resync_neighbors", true, "Также слать обновление для шести соседних блоков");

        Module books = module("recipe_book", "Книги рецептов: все разрешённые рецепты доступны сразу");
        bool(books, "unlock_all", true, "Открывать все рецепты при входе и перезагрузке датапаков без уведомлений");

        Module updater = module("updater", "Проверка обновлений мода на GitHub при запуске сервера");
        bool(updater, "enabled", true, "Проверять обновления при старте сервера и уведомлять опов в чате");
    }

    public static void resetToDefaults() {
        for (Module m : MODULES.values()) {
            for (Setting s : m.settings.values()) {
                s.reset();
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Loading / saving
    // ---------------------------------------------------------------------------------------------

    public static void load(MinecraftServer server) {
        resetToDefaults();
        file = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("serverbalance.json");
        if (!Files.exists(file)) {
            save();
            return;
        }
        try {
            JsonElement parsed = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) {
                return;
            }
            JsonObject root = parsed.getAsJsonObject();
            for (Module m : MODULES.values()) {
                JsonElement moduleElement = root.get(m.name);
                if (moduleElement == null || !moduleElement.isJsonObject()) {
                    continue;
                }
                JsonObject moduleObject = moduleElement.getAsJsonObject();
                for (Setting s : m.settings.values()) {
                    JsonElement valueElement = moduleObject.get(s.key);
                    if (valueElement == null || !valueElement.isJsonPrimitive()) {
                        continue;
                    }
                    String raw = valueElement.getAsString();
                    if (!s.set(raw)) {
                        ServerBalance.LOGGER.warn("Invalid value '{}' for {}.{}, using default", raw, m.name, s.key);
                    }
                }
            }
        } catch (Exception e) {
            ServerBalance.LOGGER.error("Failed to read serverbalance.json, defaults are used", e);
        }
    }

    public static void save() {
        if (file == null) {
            return;
        }
        JsonObject root = new JsonObject();
        for (Module m : MODULES.values()) {
            JsonObject moduleObject = new JsonObject();
            for (Setting s : m.settings.values()) {
                switch (s.type) {
                    case BOOL -> moduleObject.addProperty(s.key, (Boolean) s.value());
                    case INT -> moduleObject.addProperty(s.key, (Integer) s.value());
                    case DOUBLE -> moduleObject.addProperty(s.key, (Double) s.value());
                    case STRING -> moduleObject.addProperty(s.key, (String) s.value());
                }
            }
            root.add(m.name, moduleObject);
        }
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            Files.writeString(file, GSON.toJson(root) + System.lineSeparator(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            ServerBalance.LOGGER.error("Failed to save serverbalance.json", e);
        }
    }

    /** Ensures config is usable even if an event fires before ServerAboutToStart. */
    public static void ensureLoaded(MinecraftServer server) {
        if (file == null && server != null) {
            load(server);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Accessors
    // ---------------------------------------------------------------------------------------------

    public static Map<String, Module> modules() {
        return MODULES;
    }

    public static Module module(String name) {
        return MODULES.get(name.toLowerCase(Locale.ROOT));
    }

    public static Setting setting(String module, String key) {
        Module m = module(module);
        return m == null ? null : m.settings.get(key.toLowerCase(Locale.ROOT));
    }

    public static boolean bool(String module, String key) {
        Setting s = setting(module, key);
        return s != null && Boolean.TRUE.equals(s.value());
    }

    public static int integer(String module, String key) {
        Setting s = setting(module, key);
        return s == null ? 0 : (Integer) s.value();
    }

    public static double dbl(String module, String key) {
        Setting s = setting(module, key);
        return s == null ? 0.0 : (Double) s.value();
    }

    public static String str(String module, String key) {
        Setting s = setting(module, key);
        return s == null ? "" : (String) s.value();
    }

    public static List<String> moduleNames() {
        return new ArrayList<>(MODULES.keySet());
    }
}
