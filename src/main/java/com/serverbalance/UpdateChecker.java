package com.serverbalance;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/**
 * Проверка обновлений мода при запуске сервера (GitHub API releases/latest).
 *
 * Работает в фоновом потоке, чтобы не блокировать старт сервера. Если вышла
 * новая версия — пишет в консоль сервера и в чат игрокам с правами 2+.
 */
public class UpdateChecker {

    /** Текущая версия мода — поднимается вместе с gradle.properties. */
    public static final String CURRENT_VERSION = "1.0.5";

    private static final String RELEASES_API = "https://api.github.com/repos/AmilicK/serverbalance/releases/latest";
    private static final Pattern TAG = Pattern.compile("\"tag_name\"\\s*:\\s*\"v?(\\d+\\.\\d+\\.\\d+)\"");

    public UpdateChecker() {
    }

    @SubscribeEvent
    public void onServerStarted(ServerStartedEvent event) {
        if (!BalanceConfig.bool("updater", "enabled")) {
            return;
        }
        new Thread(() -> checkForUpdates(event.getServer()), "serverbalance-update-checker").start();
    }

    private static void checkForUpdates(MinecraftServer server) {
        try {
            HttpClient client = HttpClient.newBuilder()
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .build();
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(RELEASES_API))
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "ServerBalance/" + CURRENT_VERSION)
                    .timeout(java.time.Duration.ofSeconds(10))
                    .GET()
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                ServerBalance.LOGGER.warn("serverbalance: проверка обновлений — HTTP {}", response.statusCode());
                return;
            }
            String body = response.body();
            Matcher m = TAG.matcher(body);
            if (!m.find()) {
                ServerBalance.LOGGER.warn("serverbalance: проверка обновлений — не нашли tag_name в ответе GitHub");
                return;
            }
            String remote = m.group(1);
            if (isNewer(remote, CURRENT_VERSION)) {
                Component msg = Component.literal("[Server Balance] Доступна новая версия ")
                        .withStyle(ChatFormatting.GOLD)
                        .append(Component.literal("v" + remote).withStyle(ChatFormatting.GREEN).withStyle(ChatFormatting.BOLD))
                        .append(Component.literal(" (у вас v" + CURRENT_VERSION + "). ")
                                .withStyle(ChatFormatting.GOLD))
                        .append(Component.literal("https://github.com/AmilicK/serverbalance/releases/latest")
                                .withStyle(ChatFormatting.AQUA));
                ServerBalance.LOGGER.info("serverbalance: новая версия мода v{} (у вас v{})", remote, CURRENT_VERSION);
                for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                    if (hasOpLevel(player)) {
                        player.sendSystemMessage(msg);
                    }
                }
            } else {
                ServerBalance.LOGGER.info("serverbalance: проверка обновлений — у вас последняя версия v{}", CURRENT_VERSION);
            }
        } catch (Exception e) {
            ServerBalance.LOGGER.warn("serverbalance: проверка обновлений не удалась: {}", e.getMessage());
        }
    }

    /**
     * Сравнение версий вида 1.0.3 / 1.0.10. remote > local → true.
     */
    private static boolean isNewer(String remote, String local) {
        String[] r = remote.split("\\.");
        String[] l = local.split("\\.");
        int n = Math.max(r.length, l.length);
        for (int i = 0; i < n; i++) {
            int rv = i < r.length ? parse(r[i]) : 0;
            int lv = i < l.length ? parse(l[i]) : 0;
            if (rv != lv) {
                return rv > lv;
            }
        }
        return false;
    }

    private static int parse(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** У игрока право команды уровня 2+ (опы). */
    private static boolean hasOpLevel(ServerPlayer player) {
        return player.permissions()
                .hasPermission(new net.minecraft.server.permissions.Permission.HasCommandLevel(
                        net.minecraft.server.permissions.PermissionLevel.byId(2)));
    }
}