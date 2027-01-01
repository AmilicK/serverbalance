package com.serverbalance;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Server-authoritative recipe data and immediate, quiet recipe discovery. */
public final class RecipeBookEvents {
    private final Set<UUID> pending = new HashSet<>();

    @SubscribeEvent
    public void onSync(OnDatapackSyncEvent event) {
        event.sendRecipes(RecipeType.BREWING, RecipeType.STONECUTTING);
        event.getRelevantPlayers().forEach(player -> pending.add(player.getUUID()));
    }

    @SubscribeEvent
    public void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) pending.add(player.getUUID());
    }

    @SubscribeEvent
    public void onTick(ServerTickEvent.Post event) {
        if (pending.isEmpty()) return;
        var players = Set.copyOf(pending);
        pending.clear();
        if (!BalanceConfig.bool("recipe_book", "unlock_all")) return;
        for (UUID id : players) {
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(id);
            if (player == null) continue;
            unlockAll(player);
        }
    }

    public static void unlockAll(ServerPlayer player) {
        var manager = player.level().getServer().getRecipeManager();
        var book = player.getRecipeBook();
        int added = 0;
        for (var holder : manager.getLearnableRecipes()) {
            if (holder.value().isSpecial()) continue;
            if (!book.contains(holder.id())) {
                book.add(holder.id());
                book.removeHighlight(holder.id());
                added++;
            }
        }
        // Initial-style sync has no thousands of unlock toasts and no forged advancements.
        book.sendInitialRecipeBook(player);
        ServerBalance.LOGGER.info("recipe_book: {} recipes unlocked for {}", added, player.getScoreboardName());
    }
}
