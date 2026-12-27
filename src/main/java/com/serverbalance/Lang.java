package com.serverbalance;

import java.text.MessageFormat;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;

/**
 * Player-visible strings go through {@link #t(CommandSourceStack, String, Object[])}:
 * <ul>
 *   <li>Command executed by a player -> {@link Component#translatable(String, Object[])}.
 *       The client renders it in the player's own language (en_us/ru_ru/other), so an
 *       English client sees English, a Russian client sees Russian, anything else falls
 *       back to English (en_us.json is the default).
 *   <li>Console (no player) -> English literal fallback from {@link #EN}.
 * </ul>
 * Translation keys live in {@code assets/serverbalance/lang/{en_us,ru_ru}.json}.
 */
public final class Lang {

    private static final Map<String, String> EN = new HashMap<>();

    private static void put(String key, String value) {
        EN.put(key, value);
    }

    static {
        // --- commands ---
        put("sbal.status.title", "Server Balance — modules:");
        put("sbal.status.line", " • {0} — {1} ({2} settings)");
        put("sbal.status.enabled", "enabled");
        put("sbal.status.disabled", "disabled");
        put("sbal.status.setup", "Setup: /sbalance set <module> <key> <value>");
        put("sbal.help.1", "/sbalance — module status");
        put("sbal.help.2", "/sbal list — list modules");
        put("sbal.help.3", "/sbal show <module> — all settings of a module");
        put("sbal.help.4", "/sbal show <module> <key> — setting value");
        put("sbal.help.5", "/sbal set <module> <key> <value> — change and save");
        put("sbal.help.6", "/sbal toggle <module> — enable/disable mechanic");
        put("sbal.help.7", "/sbal reset <module> [key] — reset to defaults");
        put("sbal.help.8", "/sbal reload — reload serverbalance.json");
        put("sbal.help.admin", "Commands are for administrators only (permission level 2+)");
        put("sbal.list.title", "Server Balance modules:");
        put("sbal.list.line", " • {0} — {1}");
        put("sbal.err.unknown_module", "Unknown module: {0}");
        put("sbal.show.module", "[{0}] {1}");
        put("sbal.err.unknown_setting", "Unknown setting: {0}.{1}");
        put("sbal.show.setting", "{0}.{1} = {2}");
        put("sbal.show.default", "Default: {0} | Allowed: {1}");
        put("sbal.err.invalid_value", "Invalid value '{2}' for {0}.{1}");
        put("sbal.cmd.saved", "Saved: {0}.{1} = {2}");
        put("sbal.err.no_toggle", "Module {0} has no enabled toggle");
        put("sbal.cmd.toggled_on", "Module {0} enabled");
        put("sbal.cmd.toggled_off", "Module {0} disabled");
        put("sbal.cmd.reset_module", "Module {0} reset to defaults");
        put("sbal.cmd.reset_setting", "Reset: {0}.{1} = {2}");
        put("sbal.cmd.reloaded", "serverbalance.json reloaded");
        put("sbal.err.player_not_found", "Player not found: run as player or specify nickname");
        put("sbal.err.liminal_not_loaded", "Dimension serverbalance:liminal is not loaded");
        put("sbal.cmd.liminal_go", "Pulled into the Liminal: {0}");
        put("sbal.cmd.liminal_return", "Return from the Liminal: {0}");
        put("sbal.cmd.hallucinate", "Hallucination: {0}");

        // --- modules ---
        put("sbal.module.respawn", "Respawn sickness");
        put("sbal.module.desc.respawn", "Random HP and hunger after respawn");
        put("sbal.module.death_wear", "Death wear");
        put("sbal.module.desc.death_wear", "Armor and hotbar lose % durability on death");
        put("sbal.module.totem", "Totem sickness");
        put("sbal.module.desc.totem", "Cooldown; re-activation burns the totem without saving");
        put("sbal.module.shield", "Shields");
        put("sbal.module.desc.shield", "Partial absorption, netherite upgrade, parry");
        put("sbal.module.sleep", "Sleep limits");
        put("sbal.module.desc.sleep", "Armor, hunger cost, cooldown, daytime sleep");
        put("sbal.module.elytra", "Elytra");
        put("sbal.module.desc.elytra", "Rain damage, flight fatigue, rocket cooldown, lightning");
        put("sbal.module.alchemy", "Alchemy");
        put("sbal.module.desc.alchemy", "Toxicity, potion pouch, mixing, cauldron AoE, special potions");
        put("sbal.module.bosses", "Bosses");
        put("sbal.module.desc.bosses", "Anti-stuck, explosion immunity, bed/anchor ban");
        put("sbal.module.beacon", "Beacon potion slot");
        put("sbal.module.desc.beacon", "Extra potion slot with timer and AoE effects");
        put("sbal.module.drops", "Iron golem / piglin drops");
        put("sbal.module.desc.drops", "Drops only when killed by a player");
        put("sbal.module.mending", "Mending removal");
        put("sbal.module.desc.mending", "Mending removed; repair potion from phantom membrane");
        put("sbal.module.nether", "Nether heights");
        put("sbal.module.desc.nether", "Debuffs and damage above Y=128");
        put("sbal.module.liminal", "Liminal dimension");
        put("sbal.module.desc.liminal", "Hallucinations after sleep; \"the Liminal\" dimension");
        put("sbal.module.updater", "Update checker");
        put("sbal.module.desc.updater", "Checks GitHub for new releases at server start");

        // --- alchemy ---
        put("bal.alchemy.overdose", "Alchemy overdose!");
        put("bal.alchemy.cauldron", "Potion from cauldron: {0} entities affected");
        put("bal.alchemy.anti_teleport", "Anti-Teleport: ender pearl blocked");

        // --- combat ---
        put("bal.combat.respawn", "Respawn sickness: HP {0}");
        put("bal.combat.totem_burned", "Totem sickness: totem burned! {0} left");
        put("bal.combat.totem_saved", "Totem saved you. Next works in {0}");
        put("bal.combat.totem_no_save", "Totem sickness: no salvation.");

        // --- elytra ---
        put("bal.elytra.storm", "Storm strikes elytra!");
        put("bal.elytra.fatigue", "Flight fatigue");
        put("bal.elytra.rocket", "Firework rocket not ready yet");

        // --- liminal ---
        put("bal.liminal.hallucination", "...something seeps through... reality thins...");
        put("bal.liminal.pulled", "...you fell into the Liminal...");
        put("bal.liminal.returned", "...you open your eyes...");

        // --- mending ---
        put("bal.mending.repaired", "Mending: restored {0} durability");

        // --- nether ---
        put("bal.nether.height_warn", "Nether height: heat and pressure ({0}+)");
        put("bal.nether.height_build", "Cannot build above {0} in the Nether!");

        // --- sleep ---
        put("bal.sleep.no_heavy_armor", "Cannot sleep in heavy armor");
        put("bal.sleep.no_armor", "Cannot sleep in armor");
        put("bal.sleep.cooldown", "Cannot sleep every night. Rest available in %1$s:%2$s");
        put("bal.sleep.hunger_cost", "Sleep burned satiety: -{0} hunger");

        // --- updater ---
        put("bal.updater.update", "[Server Balance] New version available: {0} (you have v{1}). {2}");

        // --- potion pouch ---
        put("bal.pouch.title", "Potion Pouch");
        put("bal.pouch.tooltip", "Potion Pouch — {0} potion(s)");
        put("bal.pouch.empty", "Potion Pouch is empty");
        put("bal.pouch.drink_last", "Drank last potion from pouch");
        put("bal.pouch.drink_first", "Drank first potion from pouch");
        put("bal.pouch.no_potions", "Potion Pouch is empty");
    }

    private Lang() {
    }

    /**
     * Localized message for a command source. Players get a translatable component
     * (rendered by the client in its own language); console gets an English literal.
     */
    public static MutableComponent t(CommandSourceStack source, String key, Object... args) {
        if (source.getPlayer() != null) {
            return Component.translatable(key, args);
        }
        String en = EN.getOrDefault(key, key);
        if (args.length > 0) {
            try {
                en = MessageFormat.format(en, args);
            } catch (IllegalArgumentException ignored) {
                // fall back to raw template
            }
        }
        return Component.literal(en);
    }
}
