package com.serverbalance;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.network.chat.Component;
import java.util.Locale;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** Admin-only command interface: /sbalance (alias /sbal). Requires permission level 2 (gamemaster). */
public class BalanceCommands {

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(build("sbalance"));
        event.getDispatcher().register(build("sbal"));
    }

    private LiteralArgumentBuilder<CommandSourceStack> build(String name) {
        return Commands.literal(name)
                .requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)))
                .executes(ctx -> status(ctx.getSource()))
                .then(Commands.literal("help").executes(ctx -> help(ctx.getSource())))
                .then(Commands.literal("list").executes(ctx -> list(ctx.getSource())))
                .then(Commands.literal("show")
                        .then(Commands.argument("module", StringArgument.word())
                                .suggests(SuggestionProviders.serverOnly((server, ctx, builder) -> {
                                    suggestModules(builder);
                                    return builder.buildFuture();
                                }))
                                .executes(ctx -> showModule(ctx.getSource(), StringArgument.getString(ctx, "module")))
                                .then(Commands.argument("key", StringArgument.word())
                                        .suggests(SuggestionProviders.serverOnly((server, ctx, builder) -> {
                                            suggestKeys(builder, StringArgument.getString(ctx, "module"));
                                            return builder.buildFuture();
                                        }))
                                        .executes(ctx -> showSetting(ctx.getSource(),
                                                StringArgument.getString(ctx, "module"),
                                                StringArgument.getString(ctx, "key"))))))
                .then(Commands.literal("set")
                        .then(Commands.argument("module", StringArgument.word())
                                .suggests(SuggestionProviders.serverOnly((server, ctx, builder) -> {
                                    suggestModules(builder);
                                    return builder.buildFuture();
                                }))
                                .then(Commands.argument("key", StringArgument.word())
                                        .suggests(SuggestionProviders.serverOnly((server, ctx, builder) -> {
                                            suggestKeys(builder, StringArgument.getString(ctx, "module"));
                                            return builder.buildFuture();
                                        }))
                                        .then(Commands.argument("value", StringArgument.greedyString())
                                                .suggests(SuggestionProviders.serverOnly((server, ctx, builder) -> {
                                                    suggestValues(builder, StringArgument.getString(ctx, "module"),
                                                            StringArgument.getString(ctx, "key"));
                                                    return builder.buildFuture();
                                                }))
                                                .executes(ctx -> set(ctx.getSource(),
                                                        StringArgument.getString(ctx, "module"),
                                                        StringArgument.getString(ctx, "key"),
                                                        StringArgument.getString(ctx, "value")))))))
                .then(Commands.literal("toggle")
                        .then(Commands.argument("module", StringArgument.word())
                                .suggests(SuggestionProviders.serverOnly((server, ctx, builder) -> {
                                    suggestModules(builder);
                                    return builder.buildFuture();
                                }))
                                .executes(ctx -> toggle(ctx.getSource(), StringArgument.getString(ctx, "module")))))
                .then(Commands.literal("reset")
                        .then(Commands.argument("module", StringArgument.word())
                                .suggests(SuggestionProviders.serverOnly((server, ctx, builder) -> {
                                    suggestModules(builder);
                                    return builder.buildFuture();
                                }))
                                .executes(ctx -> resetModule(ctx.getSource(), StringArgument.getString(ctx, "module")))
                                .then(Commands.argument("key", StringArgument.word())
                                        .suggests(SuggestionProviders.serverOnly((server, ctx, builder) -> {
                                            suggestKeys(builder, StringArgument.getString(ctx, "module"));
                                            return builder.buildFuture();
                                        }))
                                        .executes(ctx -> resetSetting(ctx.getSource(),
                                                StringArgument.getString(ctx, "module"),
                                                StringArgument.getString(ctx, "key"))))))
                .then(Commands.literal("liminal")
                        .executes(ctx -> liminalGo(ctx.getSource(), null))
                        .then(Commands.literal("return")
                                .executes(ctx -> liminalReturn(ctx.getSource(), null))
                                .then(Commands.argument("target", StringArgument.word())
                                        .suggests(SuggestionProviders.serverOnly((server, ctx, builder) -> {
                                            suggestOnlinePlayers(server, builder);
                                            return builder.buildFuture();
                                        }))
                                        .executes(ctx -> liminalReturn(ctx.getSource(),
                                                StringArgument.getString(ctx, "target")))))
                        .then(Commands.argument("target", StringArgument.word())
                                .suggests(SuggestionProviders.serverOnly((server, ctx, builder) -> {
                                    suggestOnlinePlayers(server, builder);
                                    return builder.buildFuture();
                                }))
                                .executes(ctx -> liminalGo(ctx.getSource(),
                                        StringArgument.getString(ctx, "target")))))
                .then(Commands.literal("hallucinate")
                        .then(Commands.argument("target", StringArgument.word())
                                .suggests(SuggestionProviders.serverOnly((server, ctx, builder) -> {
                                    suggestOnlinePlayers(server, builder);
                                    return builder.buildFuture();
                                }))
                                .executes(ctx -> hallucinateCmd(ctx.getSource(),
                                        StringArgument.getString(ctx, "target")))))
                .then(Commands.literal("heat")
                        .then(Commands.literal("status")
                                .executes(ctx -> heatStatus(ctx.getSource())))
                        .then(Commands.literal("cool")
                                .then(Commands.argument("amount", StringArgument.word())
                                        .executes(ctx -> heatCool(ctx.getSource(),
                                                StringArgument.getString(ctx, "amount")))))
                        .then(Commands.literal("add")
                                .then(Commands.argument("amount", StringArgument.word())
                                        .executes(ctx -> heatAdd(ctx.getSource(),
                                                StringArgument.getString(ctx, "amount"))))))
                .then(Commands.literal("villager")
                        .then(Commands.argument("target", StringArgument.word())
                                .suggests(SuggestionProviders.serverOnly((server, ctx, builder) -> {
                                    suggestOnlinePlayers(server, builder);
                                    return builder.buildFuture();
                                }))
                                .executes(ctx -> villagerStatus(ctx.getSource(),
                                        StringArgument.getString(ctx, "target")))))
                .then(Commands.literal("reload").executes(ctx -> reload(ctx.getSource())));
    }

    // ---------------------------------------------------------------------------------------------
    // Execution
    // ---------------------------------------------------------------------------------------------

    private static int status(CommandSourceStack source) {
        BalanceConfig.ensureLoaded(source.getServer());
        source.sendSuccess(() -> Lang.t(source, "sbal.status.title").withStyle(ChatFormatting.GOLD), false);
        for (var module : BalanceConfig.modules().values()) {
            boolean enabled = BalanceConfig.bool(module.name, "enabled");
            Component name = Lang.t(source, "sbal.module." + module.name);
            Component state = Lang.t(source, enabled ? "sbal.status.enabled" : "sbal.status.disabled");
            source.sendSuccess(() -> Lang.t(source, "sbal.status.line", name, state, module.settings.size())
                    .withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.GRAY), false);
        }
        source.sendSuccess(() -> Lang.t(source, "sbal.status.setup").withStyle(ChatFormatting.YELLOW), false);
        return 1;
    }

    private static int help(CommandSourceStack source) {
        source.sendSuccess(() -> Lang.t(source, "sbal.help.1").withStyle(ChatFormatting.YELLOW), false);
        source.sendSuccess(() -> Lang.t(source, "sbal.help.2").withStyle(ChatFormatting.YELLOW), false);
        source.sendSuccess(() -> Lang.t(source, "sbal.help.3").withStyle(ChatFormatting.YELLOW), false);
        source.sendSuccess(() -> Lang.t(source, "sbal.help.4").withStyle(ChatFormatting.YELLOW), false);
        source.sendSuccess(() -> Lang.t(source, "sbal.help.5").withStyle(ChatFormatting.YELLOW), false);
        source.sendSuccess(() -> Lang.t(source, "sbal.help.6").withStyle(ChatFormatting.YELLOW), false);
        source.sendSuccess(() -> Lang.t(source, "sbal.help.7").withStyle(ChatFormatting.YELLOW), false);
        source.sendSuccess(() -> Lang.t(source, "sbal.help.8").withStyle(ChatFormatting.YELLOW), false);
        source.sendSuccess(() -> Lang.t(source, "sbal.help.admin").withStyle(ChatFormatting.GRAY), false);
        return 1;
    }

    private static int list(CommandSourceStack source) {
        BalanceConfig.ensureLoaded(source.getServer());
        source.sendSuccess(() -> Lang.t(source, "sbal.list.title").withStyle(ChatFormatting.GOLD), false);
        for (var module : BalanceConfig.modules().values()) {
            Component name = Lang.t(source, "sbal.module." + module.name);
            Component desc = Lang.t(source, "sbal.module.desc." + module.name);
            source.sendSuccess(() -> Lang.t(source, "sbal.list.line", name, desc)
                    .withStyle(ChatFormatting.WHITE), false);
        }
        return 1;
    }

    private static int showModule(CommandSourceStack source, String moduleName) {
        BalanceConfig.ensureLoaded(source.getServer());
        BalanceConfig.Module module = BalanceConfig.module(moduleName);
        if (module == null) {
            source.sendFailure(Lang.t(source, "sbal.err.unknown_module", moduleName));
            return 0;
        }
        Component name = Lang.t(source, "sbal.module." + module.name);
        Component desc = Lang.t(source, "sbal.module.desc." + module.name);
        source.sendSuccess(() -> Lang.t(source, "sbal.show.module", name, desc)
                .withStyle(ChatFormatting.GOLD), false);
        if ("collective_difficulty".equals(module.name)) {
            showThreatState(source);
        }
        for (BalanceConfig.Setting setting : module.settings.values()) {
            source.sendSuccess(() -> Lang.t(source, "sbal.show.line", setting.key, setting.valueString(),
                    setting.defaultValue, setting.rangeDescription()).withStyle(ChatFormatting.WHITE), false);
        }
        return 1;
    }

    private static int showSetting(CommandSourceStack source, String moduleName, String key) {
        BalanceConfig.ensureLoaded(source.getServer());
        BalanceConfig.Setting setting = BalanceConfig.setting(moduleName, key);
        if (setting == null) {
            source.sendFailure(Lang.t(source, "sbal.err.unknown_setting", moduleName, key));
            return 0;
        }
        source.sendSuccess(() -> Lang.t(source, "sbal.show.setting", setting.module, setting.key, setting.valueString())
                .withStyle(ChatFormatting.GREEN), false);
        source.sendSuccess(() -> Lang.t(source, "sbal.show.default", setting.defaultValue, setting.rangeDescription())
                .withStyle(ChatFormatting.GRAY), false);
        source.sendSuccess(() -> Component.literal(setting.comment).withStyle(ChatFormatting.WHITE), false);
        return 1;
    }

    private static int set(CommandSourceStack source, String moduleName, String key, String rawValue) {
        BalanceConfig.ensureLoaded(source.getServer());
        BalanceConfig.Setting setting = BalanceConfig.setting(moduleName, key);
        if (setting == null) {
            source.sendFailure(Lang.t(source, "sbal.err.unknown_setting", moduleName, key));
            return 0;
        }
        String value = rawValue.trim();
        if (!setting.set(value)) {
            source.sendFailure(Lang.t(source, "sbal.err.invalid_value", setting.module, setting.key, value));
            return 0;
        }
        BalanceConfig.save();
        source.sendSuccess(() -> Lang.t(source, "sbal.cmd.saved", setting.module, setting.key, setting.valueString())
                .withStyle(ChatFormatting.GREEN), true);
        if ("chunk_spawn_limit".equals(moduleName)) {
            ChunkSpawnLimit.reconfigure(source.getServer());
        }
        return 1;
    }

    private static int toggle(CommandSourceStack source, String moduleName) {
        BalanceConfig.ensureLoaded(source.getServer());
        BalanceConfig.Module module = BalanceConfig.module(moduleName);
        if (module == null) {
            source.sendFailure(Lang.t(source, "sbal.err.unknown_module", moduleName));
            return 0;
        }
        BalanceConfig.Setting enabled = module.settings.get("enabled");
        if (enabled == null) {
            source.sendFailure(Lang.t(source, "sbal.err.no_toggle", module.name));
            return 0;
        }
        boolean newValue = !BalanceConfig.bool(module.name, "enabled");
        enabled.set(Boolean.toString(newValue));
        BalanceConfig.save();
        source.sendSuccess(() -> Lang.t(source, newValue ? "sbal.cmd.toggled_on" : "sbal.cmd.toggled_off", module.name)
                .withStyle(newValue ? ChatFormatting.GREEN : ChatFormatting.RED), true);
        if ("chunk_spawn_limit".equals(moduleName)) {
            ChunkSpawnLimit.reconfigure(source.getServer());
        }
        return 1;
    }

    private static int resetModule(CommandSourceStack source, String moduleName) {
        BalanceConfig.ensureLoaded(source.getServer());
        BalanceConfig.Module module = BalanceConfig.module(moduleName);
        if (module == null) {
            source.sendFailure(Lang.t(source, "sbal.err.unknown_module", moduleName));
            return 0;
        }
        for (BalanceConfig.Setting setting : module.settings.values()) {
            setting.reset();
        }
        BalanceConfig.save();
        if ("chunk_spawn_limit".equals(moduleName)) {
            ChunkSpawnLimit.reconfigure(source.getServer());
        }
        source.sendSuccess(() -> Lang.t(source, "sbal.cmd.reset_module", module.name)
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int resetSetting(CommandSourceStack source, String moduleName, String key) {
        BalanceConfig.ensureLoaded(source.getServer());
        BalanceConfig.Setting setting = BalanceConfig.setting(moduleName, key);
        if (setting == null) {
            source.sendFailure(Lang.t(source, "sbal.err.unknown_setting", moduleName, key));
            return 0;
        }
        setting.reset();
        BalanceConfig.save();
        source.sendSuccess(() -> Lang.t(source, "sbal.cmd.reset_setting", setting.module, setting.key, setting.valueString())
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static void showThreatState(CommandSourceStack source) {
        ThreatState st = ThreatState.state();
        if (st == null) {
            return;
        }
        double world = st.globalThreat();
        int tier = ThreatState.tierOf(world);
        source.sendSuccess(() -> Lang.t(source, "sbal.show.threat",
                ThreatState.fmt(world), tier, ThreatState.fmt(st.baseHeat()),
                ThreatState.fmt(st.globalPenalty()), ThreatState.fmt(st.chunkStressMax()),
                st.chunkCount(), st.dragonKills(), Math.round(st.dragonMaxHealth())).withStyle(ChatFormatting.RED), false);
        List<java.util.Map.Entry<String, Float>> top = new ArrayList<>(st.chunkStressView().entrySet());
        top.sort((a, b) -> Float.compare(b.getValue(), a.getValue()));
        for (int i = 0; i < Math.min(5, top.size()); i++) {
            java.util.Map.Entry<String, Float> e = top.get(i);
            source.sendSuccess(() -> Lang.t(source, "sbal.show.threat_chunk", e.getKey(),
                    ThreatState.fmt(e.getValue())).withStyle(ChatFormatting.GRAY), false);
        }
    }

    private static int heatCool(CommandSourceStack source, String rawAmount) {
        BalanceConfig.ensureLoaded(source.getServer());
        ThreatState st = ThreatState.state();
        if (st == null) {
            source.sendFailure(Lang.t(source, "sbal.err.heat_not_loaded"));
            return 0;
        }
        if (!BalanceConfig.bool("collective_difficulty", "heat_cool_command")) {
            source.sendFailure(Lang.t(source, "sbal.err.heat_cool_disabled"));
            return 0;
        }
        double amount;
        try {
            amount = Double.parseDouble(rawAmount.replace(',', '.'));
        } catch (NumberFormatException e) {
            source.sendFailure(Lang.t(source, "sbal.err.bad_amount", rawAmount));
            return 0;
        }
        if (Double.isNaN(amount) || amount < 0.0 || amount > 1.0) {
            source.sendFailure(Lang.t(source, "sbal.err.bad_amount", rawAmount));
            return 0;
        }
        ThreatState.coolByAmount(amount);
        source.sendSuccess(() -> Lang.t(source, "sbal.cmd.heat_cooled",
                ThreatState.fmt(amount), ThreatState.fmt(st.baseHeat())).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int heatStatus(CommandSourceStack source) {
        BalanceConfig.ensureLoaded(source.getServer());
        ThreatState st = ThreatState.state();
        if (st == null) {
            source.sendFailure(Lang.t(source, "sbal.err.heat_not_loaded"));
            return 0;
        }
        double world = st.globalThreat();
        int tier = ThreatState.tierOf(world);
        source.sendSuccess(() -> Lang.t(source, "sbal.show.threat",
                ThreatState.fmt(world), tier, ThreatState.fmt(st.baseHeat()),
                ThreatState.fmt(st.globalPenalty()), ThreatState.fmt(st.chunkStressAvg()),
                st.chunkCount(), st.dragonKills(), Math.round(st.dragonMaxHealth())).withStyle(ChatFormatting.RED), false);
        List<java.util.Map.Entry<String, Float>> top = new ArrayList<>(st.chunkStressView().entrySet());
        top.sort((a, b) -> Float.compare(b.getValue(), a.getValue()));
        for (int i = 0; i < Math.min(5, top.size()); i++) {
            java.util.Map.Entry<String, Float> e = top.get(i);
            source.sendSuccess(() -> Lang.t(source, "sbal.show.threat_chunk", e.getKey(),
                    ThreatState.fmt(e.getValue())).withStyle(ChatFormatting.GRAY), false);
        }
        // Вклад игроков за минуту (упрощённо: текущее окно)
        boolean any = false;
        for (var e : ThreatState.state().playerWindowsView().entrySet()) {
            if (e.getValue().gain > 0.001) {
                source.sendSuccess(() -> Lang.t(source, "sbal.show.heat_player",
                        e.getKey().toString(), ThreatState.fmt(e.getValue().gain))
                        .withStyle(ChatFormatting.YELLOW), false);
                any = true;
            }
        }
        if (!any) {
            source.sendSuccess(() -> Lang.t(source, "sbal.show.heat_none").withStyle(ChatFormatting.GRAY), false);
        }
        return 1;
    }

    private static int heatAdd(CommandSourceStack source, String rawAmount) {
        BalanceConfig.ensureLoaded(source.getServer());
        ThreatState st = ThreatState.state();
        if (st == null) {
            source.sendFailure(Lang.t(source, "sbal.err.heat_not_loaded"));
            return 0;
        }
        double amount;
        try {
            amount = Double.parseDouble(rawAmount.replace(',', '.'));
        } catch (NumberFormatException e) {
            source.sendFailure(Lang.t(source, "sbal.err.bad_amount", rawAmount));
            return 0;
        }
        if (Double.isNaN(amount) || amount < 0.0 || amount > 1.0) {
            source.sendFailure(Lang.t(source, "sbal.err.bad_amount", rawAmount));
            return 0;
        }
        st.addPenalty(amount);
        source.sendSuccess(() -> Lang.t(source, "sbal.cmd.heat_added",
                ThreatState.fmt(amount), ThreatState.fmt(st.globalPenalty())).withStyle(ChatFormatting.RED), true);
        return 1;
    }

    private static int villagerStatus(CommandSourceStack source, String targetName) {
        BalanceConfig.ensureLoaded(source.getServer());
        ServerPlayer target = resolvePlayer(source, targetName);
        if (target == null) {
            source.sendFailure(Lang.t(source, "sbal.err.player_not_found"));
            return 0;
        }
        // Выбираем ближайшего жителя, а не первого из списка.
        var entities = target.level().getEntitiesOfClass(
                net.minecraft.world.entity.npc.villager.Villager.class,
                target.getBoundingBox().inflate(8.0));
        net.minecraft.world.entity.npc.villager.Villager villager = null;
        double best = Double.MAX_VALUE;
        for (var v : entities) {
            double d = v.distanceToSqr(target);
            if (d < best) {
                best = d;
                villager = v;
            }
        }
        if (villager == null) {
            source.sendFailure(Lang.t(source, "sbal.err.villager_not_found"));
            return 0;
        }
        Component reason = VillagerLifeGate.missingReason(villager, target);
        String villagerName = villager.getScoreboardName();
        if (reason == null) {
            source.sendSuccess(() -> Lang.t(source, "sbal.cmd.villager_ready",
                    villagerName).withStyle(ChatFormatting.GREEN), true);
        } else {
            source.sendSuccess(() -> reason, false);
        }
        return 1;
    }

    private static int reload(CommandSourceStack source) {
        BalanceConfig.load(source.getServer());
        source.sendSuccess(() -> Lang.t(source, "sbal.cmd.reloaded").withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    // ---------------------------------------------------------------------------------------------
    // Лиминальное измерение / галлюцинации (ядро 1.0.3)
    // ---------------------------------------------------------------------------------------------

    private static ServerPlayer resolvePlayer(CommandSourceStack source, String name) {
        if (name == null || name.isEmpty()) {
            return source.getEntity() instanceof ServerPlayer sp ? sp : null;
        }
        for (ServerPlayer p : source.getServer().getPlayerList().getPlayers()) {
            if (p.getScoreboardName().equalsIgnoreCase(name)) {
                return p;
            }
        }
        return null;
    }

    private static int liminalGo(CommandSourceStack source, String targetName) {
        ServerPlayer player = resolvePlayer(source, targetName);
        if (player == null) {
            source.sendFailure(Lang.t(source, "sbal.err.player_not_found"));
            return 0;
        }
        MinecraftServer server = source.getServer();
        if (server.getLevel(HallucinationEvents.LIMINAL) == null) {
            source.sendFailure(Lang.t(source, "sbal.err.liminal_not_loaded"));
            return 0;
        }
        HallucinationEvents.teleportToLiminal(server, player);
        String name = player.getScoreboardName();
        source.sendSuccess(() -> Lang.t(source, "sbal.cmd.liminal_go", name).withStyle(ChatFormatting.DARK_PURPLE), true);
        return 1;
    }

    private static int liminalReturn(CommandSourceStack source, String targetName) {
        ServerPlayer player = resolvePlayer(source, targetName);
        if (player == null) {
            source.sendFailure(Lang.t(source, "sbal.err.player_not_found"));
            return 0;
        }
        HallucinationEvents.returnFromLiminal(source.getServer(), player);
        String name = player.getScoreboardName();
        source.sendSuccess(() -> Lang.t(source, "sbal.cmd.liminal_return", name).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int hallucinateCmd(CommandSourceStack source, String targetName) {
        ServerPlayer player = resolvePlayer(source, targetName);
        if (player == null) {
            source.sendFailure(Lang.t(source, "sbal.err.player_not_found"));
            return 0;
        }
        HallucinationEvents.startHallucination(source.getServer(), player);
        String name = player.getScoreboardName();
        source.sendSuccess(() -> Lang.t(source, "sbal.cmd.hallucinate", name).withStyle(ChatFormatting.DARK_PURPLE), true);
        return 1;
    }

    private static void suggestOnlinePlayers(MinecraftServer server,
            com.mojang.brigadier.suggestion.SuggestionsBuilder builder) {
        String prefix = builder.getRemainingLowerCase();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            String name = p.getScoreboardName();
            if (name.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                builder.suggest(name);
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Suggestions
    // ---------------------------------------------------------------------------------------------

    private static void suggestModules(com.mojang.brigadier.suggestion.SuggestionsBuilder builder) {
        String prefix = builder.getRemainingLowerCase();
        for (String module : BalanceConfig.moduleNames()) {
            if (module.startsWith(prefix)) {
                builder.suggest(module);
            }
        }
    }

    private static void suggestKeys(com.mojang.brigadier.suggestion.SuggestionsBuilder builder, String moduleName) {
        BalanceConfig.Module module = BalanceConfig.module(moduleName);
        if (module == null) {
            return;
        }
        String prefix = builder.getRemainingLowerCase();
        for (String key : module.settings.keySet()) {
            if (key.startsWith(prefix)) {
                builder.suggest(key);
            }
        }
    }

    private static void suggestValues(com.mojang.brigadier.suggestion.SuggestionsBuilder builder, String moduleName,
            String key) {
        BalanceConfig.Setting setting = BalanceConfig.setting(moduleName, key);
        if (setting == null) {
            return;
        }
        String prefix = builder.getRemainingLowerCase();
        List<String> values = new ArrayList<>();
        switch (setting.type) {
            case BOOL -> {
                values.add("true");
                values.add("false");
            }
            case STRING -> {
                for (String allowed : setting.allowed) {
                    if (allowed.startsWith(prefix)) {
                        builder.suggest(allowed);
                    }
                }
                return;
            }
            case INT, DOUBLE -> values.add(String.valueOf(setting.defaultValue));
        }
        for (String value : values) {
            if (value.startsWith(prefix)) {
                builder.suggest(value);
            }
        }
    }
}
