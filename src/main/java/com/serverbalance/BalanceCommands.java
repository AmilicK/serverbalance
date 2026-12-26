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
                .then(Commands.literal("reload").executes(ctx -> reload(ctx.getSource())));
    }

    // ---------------------------------------------------------------------------------------------
    // Execution
    // ---------------------------------------------------------------------------------------------

    private static int status(CommandSourceStack source) {
        BalanceConfig.ensureLoaded(source.getServer());
        source.sendSuccess(() -> Component.literal("Server Balance — модули:").withStyle(ChatFormatting.GOLD), false);
        for (var module : BalanceConfig.modules().values()) {
            boolean enabled = BalanceConfig.bool(module.name, "enabled");
            source.sendSuccess(() -> Component.literal(" • " + module.name + " — "
                    + (enabled ? "включён" : "выключен") + " (" + module.settings.size() + " настроек)")
                    .withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.GRAY), false);
        }
        source.sendSuccess(() -> Component.literal("Настройка: /sbalance set <модуль> <ключ> <значение>")
                .withStyle(ChatFormatting.YELLOW), false);
        return 1;
    }

    private static int help(CommandSourceStack source) {
        String[] lines = {
                "/sbalance — статус модулей",
                "/sbalance list — список модулей",
                "/sbalance show <модуль> — все настройки модуля",
                "/sbalance show <модуль> <ключ> — значение настройки",
                "/sbalance set <модуль> <ключ> <значение> — изменить и сохранить",
                "/sbalance toggle <модуль> — включить/выключить механику",
                "/sbalance reset <модуль> [ключ] — сбросить на стандартные значения",
                "/sbalance reload — перечитать serverbalance.json"
        };
        for (String line : lines) {
            source.sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.YELLOW), false);
        }
        source.sendSuccess(() -> Component.literal("Команды доступны только администраторам (уровень прав 2+)")
                .withStyle(ChatFormatting.GRAY), false);
        return 1;
    }

    private static int list(CommandSourceStack source) {
        BalanceConfig.ensureLoaded(source.getServer());
        source.sendSuccess(() -> Component.literal("Модули Server Balance:").withStyle(ChatFormatting.GOLD), false);
        for (var module : BalanceConfig.modules().values()) {
            source.sendSuccess(() -> Component.literal(" • " + module.name + " — " + module.description)
                    .withStyle(ChatFormatting.WHITE), false);
        }
        return 1;
    }

    private static int showModule(CommandSourceStack source, String moduleName) {
        BalanceConfig.ensureLoaded(source.getServer());
        BalanceConfig.Module module = BalanceConfig.module(moduleName);
        if (module == null) {
            source.sendFailure(Component.literal("Неизвестный модуль: " + moduleName));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("[" + module.name + "] " + module.description)
                .withStyle(ChatFormatting.GOLD), false);
        for (BalanceConfig.Setting setting : module.settings.values()) {
            String line = " " + setting.key + " = " + setting.valueString() + "  (по умолчанию "
                    + setting.defaultValue + ", " + setting.rangeDescription() + ")";
            source.sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.WHITE), false);
        }
        return 1;
    }

    private static int showSetting(CommandSourceStack source, String moduleName, String key) {
        BalanceConfig.ensureLoaded(source.getServer());
        BalanceConfig.Setting setting = BalanceConfig.setting(moduleName, key);
        if (setting == null) {
            source.sendFailure(Component.literal("Неизвестная настройка: " + moduleName + "." + key));
            return 0;
        }
        source.sendSuccess(() -> Component.literal(setting.module + "." + setting.key + " = " + setting.valueString())
                .withStyle(ChatFormatting.GREEN), false);
        source.sendSuccess(() -> Component.literal("По умолчанию: " + setting.defaultValue + " | Допустимо: "
                + setting.rangeDescription()).withStyle(ChatFormatting.GRAY), false);
        source.sendSuccess(() -> Component.literal(setting.comment).withStyle(ChatFormatting.WHITE), false);
        return 1;
    }

    private static int set(CommandSourceStack source, String moduleName, String key, String rawValue) {
        BalanceConfig.ensureLoaded(source.getServer());
        BalanceConfig.Setting setting = BalanceConfig.setting(moduleName, key);
        if (setting == null) {
            source.sendFailure(Component.literal("Неизвестная настройка: " + moduleName + "." + key));
            return 0;
        }
        String value = rawValue.trim();
        if (!setting.set(value)) {
            source.sendFailure(Component.literal("Недопустимое значение '" + value + "' для " + setting.module + "."
                    + setting.key + ". Допустимо: " + setting.rangeDescription()));
            return 0;
        }
        BalanceConfig.save();
        source.sendSuccess(() -> Component.literal("Сохранено: " + setting.module + "." + setting.key + " = "
                + setting.valueString()).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int toggle(CommandSourceStack source, String moduleName) {
        BalanceConfig.ensureLoaded(source.getServer());
        BalanceConfig.Module module = BalanceConfig.module(moduleName);
        if (module == null) {
            source.sendFailure(Component.literal("Неизвестный модуль: " + moduleName));
            return 0;
        }
        BalanceConfig.Setting enabled = module.settings.get("enabled");
        if (enabled == null) {
            source.sendFailure(Component.literal("У модуля " + module.name + " нет переключателя enabled"));
            return 0;
        }
        boolean newValue = !BalanceConfig.bool(module.name, "enabled");
        enabled.set(Boolean.toString(newValue));
        BalanceConfig.save();
        source.sendSuccess(() -> Component.literal("Модуль " + module.name + " "
                + (newValue ? "включён" : "выключен")).withStyle(newValue ? ChatFormatting.GREEN : ChatFormatting.RED),
                true);
        return 1;
    }

    private static int resetModule(CommandSourceStack source, String moduleName) {
        BalanceConfig.ensureLoaded(source.getServer());
        BalanceConfig.Module module = BalanceConfig.module(moduleName);
        if (module == null) {
            source.sendFailure(Component.literal("Неизвестный модуль: " + moduleName));
            return 0;
        }
        for (BalanceConfig.Setting setting : module.settings.values()) {
            setting.reset();
        }
        BalanceConfig.save();
        source.sendSuccess(() -> Component.literal("Модуль " + module.name + " сброшен к стандартным значениям")
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int resetSetting(CommandSourceStack source, String moduleName, String key) {
        BalanceConfig.ensureLoaded(source.getServer());
        BalanceConfig.Setting setting = BalanceConfig.setting(moduleName, key);
        if (setting == null) {
            source.sendFailure(Component.literal("Неизвестная настройка: " + moduleName + "." + key));
            return 0;
        }
        setting.reset();
        BalanceConfig.save();
        source.sendSuccess(() -> Component.literal("Сброшено: " + setting.module + "." + setting.key + " = "
                + setting.valueString()).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int reload(CommandSourceStack source) {
        BalanceConfig.load(source.getServer());
        source.sendSuccess(() -> Component.literal("serverbalance.json перечитан").withStyle(ChatFormatting.GREEN), true);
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
            source.sendFailure(Component.literal("Игрок не найден: выполняй от игрока или укажи ник"));
            return 0;
        }
        MinecraftServer server = source.getServer();
        if (server.getLevel(HallucinationEvents.LIMINAL) == null) {
            source.sendFailure(Component.literal("Измерение serverbalance:liminal не загружено"));
            return 0;
        }
        HallucinationEvents.teleportToLiminal(server, player);
        String name = player.getScoreboardName();
        source.sendSuccess(() -> Component.literal("Провал в Изнаначало: " + name).withStyle(ChatFormatting.DARK_PURPLE), true);
        return 1;
    }

    private static int liminalReturn(CommandSourceStack source, String targetName) {
        ServerPlayer player = resolvePlayer(source, targetName);
        if (player == null) {
            source.sendFailure(Component.literal("Игрок не найден: выполняй от игрока или укажи ник"));
            return 0;
        }
        HallucinationEvents.returnFromLiminal(source.getServer(), player);
        String name = player.getScoreboardName();
        source.sendSuccess(() -> Component.literal("Возврат из Изнаначала: " + name).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int hallucinateCmd(CommandSourceStack source, String targetName) {
        ServerPlayer player = resolvePlayer(source, targetName);
        if (player == null) {
            source.sendFailure(Component.literal("Игрок не найден: укажи ник"));
            return 0;
        }
        HallucinationEvents.startHallucination(source.getServer(), player);
        String name = player.getScoreboardName();
        source.sendSuccess(() -> Component.literal("Галлюцинация: " + name).withStyle(ChatFormatting.DARK_PURPLE), true);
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
