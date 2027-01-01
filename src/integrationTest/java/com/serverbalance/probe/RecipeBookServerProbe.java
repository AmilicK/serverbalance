package com.serverbalance.probe;

import com.serverbalance.RecipeBookEvents;
import com.serverbalance.ServerBalance;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.BrewingStandMenu;
import net.minecraft.world.inventory.StonecutterMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.core.component.DataComponents;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Test-only: separate world and real networked client, never included in release JAR. */
@EventBusSubscriber(modid = ServerBalance.MODID)
public final class RecipeBookServerProbe {
    private static int stage, ticks;
    private static ServerPlayer player;
    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        if (event.getServer().getPlayerList().getPlayers().isEmpty()) return;
        if (player == null) player = event.getServer().getPlayerList().getPlayers().getFirst();
        ticks++;
        if (stage == 0 && ticks > 60) {
            var recipes = event.getServer().getRecipeManager().getLearnableRecipes();
            long missing = recipes.stream().filter(r -> !r.value().isSpecial() && !player.getRecipeBook().contains(r.id())).count();
            check(missing == 0, "all allowed learnable recipes unlocked");
            check(recipes.stream().noneMatch(r -> r.id().identifier().toString().equals("minecraft:oak_stairs")), "banned crafting remains excluded");
            player.getInventory().clearContent();
            for (int i = 0; i < 3; i++) {
                ItemStack water = new ItemStack(Items.POTION);
                water.set(DataComponents.POTION_CONTENTS, new PotionContents(Potions.WATER));
                player.getInventory().add(water);
            }
            player.getInventory().add(new ItemStack(Items.NETHER_WART, 8));
            player.getInventory().add(new ItemStack(Items.BLAZE_POWDER, 8));
            player.getInventory().add(new ItemStack(Items.COBBLESTONE, 8));
            player.openMenu(new SimpleMenuProvider((id, inv, p) -> new BrewingStandMenu(id, inv), Component.literal("Brewing test")));
            stage = 1; ticks = 0;
        } else if (stage == 1 && ticks > 160) {
            var menu = player.containerMenu;
            check(menu instanceof BrewingStandMenu, "brewing menu stayed open");
            for (int i = 0; i < 3; i++) check(menu.getSlot(i).getItem().is(Items.POTION), "bottle " + i + " filled");
            check(menu.getSlot(3).getItem().is(Items.NETHER_WART), "brewing reagent autofill");
            check(menu.getSlot(4).getItem().is(Items.BLAZE_POWDER), "fuel autofill");
            check(menu.getCarried().isEmpty(), "cursor restored after autofill");
            check(total(Items.NETHER_WART) == 8 && total(Items.BLAZE_POWDER) == 8, "no items duplicated or lost");
            player.closeContainer();
            player.openMenu(new SimpleMenuProvider((id, inv, p) -> new StonecutterMenu(id, inv), Component.literal("Saw test")));
            stage = 2; ticks = 0;
        } else if (stage == 2 && ticks > 160) {
            var menu = player.containerMenu;
            check(menu instanceof StonecutterMenu, "stonecutter menu stayed open");
            check(menu.getSlot(0).getItem().is(Items.COBBLESTONE), "stonecutter input autofill");
            check(menu.getSlot(1).getItem().is(Items.COBBLESTONE_STAIRS), "stonecutter result selected");
            check(total(Items.COBBLESTONE) == 8, "stonecutter input conserved");
            check(menu.getCarried().isEmpty(), "stonecutter cursor empty");
            ServerBalance.LOGGER.info("[BOOK-TEST] ALL SERVER CHECKS PASSED");
            player.connection.disconnect(Component.literal("BOOK TEST COMPLETE"));
            event.getServer().halt(false);
            stage = 3;
        }
    }
    private static int total(net.minecraft.world.item.Item item) {
        return player.containerMenu.slots.stream().mapToInt(s -> s.getItem().is(item) ? s.getItem().getCount() : 0).sum();
    }
    private static void check(boolean value, String message) {
        if (!value) throw new IllegalStateException("[BOOK-TEST] FAIL: " + message);
        ServerBalance.LOGGER.info("[BOOK-TEST] PASS: {}", message);
    }
}
