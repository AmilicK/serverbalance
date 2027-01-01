package com.serverbalance.probe;

import com.serverbalance.ServerBalance;
import com.serverbalance.client.WorkstationRecipes;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.ImageButton;
import net.minecraft.client.gui.screens.inventory.BrewingStandScreen;
import net.minecraft.client.gui.screens.inventory.StonecutterScreen;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

@EventBusSubscriber(modid = ServerBalance.MODID, value = Dist.CLIENT)
public final class RecipeBookClientProbe {
    private static Object last;
    private static int ticks;
    private static boolean filled, captured, joined;
    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) throws Exception {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) joined = true;
        if (!(mc.gui.screen() instanceof BrewingStandScreen) && !(mc.gui.screen() instanceof StonecutterScreen)) return;
        if (last != mc.gui.screen()) { last = mc.gui.screen(); ticks = 0; filled = false; captured = false; }
        ticks++;
        if (ticks == 20) {
            var toggle = mc.gui.screen().children().stream().filter(w -> w instanceof ImageButton).map(w -> (ImageButton) w).findFirst().orElseThrow();
            toggle.onPress(null);
            ServerBalance.LOGGER.info("[BOOK-TEST] CLIENT book opened: {}", mc.gui.screen().getClass().getSimpleName());
        }
        if (ticks == 30) {
            EditBox search = mc.gui.screen().children().stream().filter(w -> w instanceof EditBox).map(w -> (EditBox) w).findFirst().orElseThrow();
            search.setValue(mc.gui.screen() instanceof BrewingStandScreen ? "Awkward" : "Cobblestone Stairs");
        }
        if (ticks == 31) {
            var filter = mc.gui.screen().children().stream().filter(w -> w instanceof net.minecraft.client.gui.components.Button b && b.getMessage().getString().equals("*")).map(w -> (AbstractButton) w).findFirst().orElseThrow();
            filter.onPress(null);
            ServerBalance.LOGGER.info("[BOOK-TEST] CLIENT available-only filter enabled");
        }
        if (ticks == 32) {
            EditBox search = mc.gui.screen().children().stream().filter(w -> w instanceof EditBox).map(w -> (EditBox) w).findFirst().orElseThrow();
            search.setFocused(true);
            var key = new net.neoforged.neoforge.client.event.ScreenEvent.KeyPressed.Pre(mc.gui.screen(), new net.minecraft.client.input.KeyEvent(69, 69, 0, false));
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(key);
            if (!key.isCanceled()) throw new IllegalStateException("search E key leaked to inventory");
            search.setFocused(false);
            ServerBalance.LOGGER.info("[BOOK-TEST] CLIENT search intercepts inventory key");
        }
        if (ticks == 40) ServerBalance.LOGGER.info("[BOOK-TEST] CHILDREN {}", mc.gui.screen().children().stream().map(c -> c.getClass().getName()).toList());
        if (ticks > 35 && !filled) {
            for (var child : mc.gui.screen().children()) {
                if (!child.getClass().getSimpleName().equals("RowButton")) continue;
                var field = child.getClass().getDeclaredField("entry"); field.setAccessible(true);
                var recipe = (WorkstationRecipes.Entry) field.get(child);
                if (recipe == null) continue;
                if (ticks == 40) ServerBalance.LOGGER.info("[BOOK-TEST] ROW {} <- {} + {}", recipe.output().getHoverName().getString(), recipe.inputs().stream().map(s -> s.getHoverName().getString()).toList(), recipe.reagents().stream().map(s -> s.getHoverName().getString()).toList());
                boolean good = mc.gui.screen() instanceof BrewingStandScreen
                        ? recipe.reagents().stream().anyMatch(s -> s.is(Items.NETHER_WART)) && recipe.inputs().stream().anyMatch(s -> s.is(Items.POTION))
                        : recipe.output().is(Items.COBBLESTONE_STAIRS) && recipe.inputs().stream().anyMatch(s -> s.is(Items.COBBLESTONE));
                if (good) {
                    ((AbstractButton) child).onPress(null);
                    filled = true;
                    ServerBalance.LOGGER.info("[BOOK-TEST] CLIENT recipe clicked: {}", recipe.output().getHoverName().getString());
                    break;
                }
            }
        }
        if (ticks > 65 && !captured) {
            captured = true;
            Screenshot.grab(mc.gameDirectory, mc.gui.screen() instanceof BrewingStandScreen ? "brewing-book.png" : "saw-book.png",
                    mc.gameRenderer.mainRenderTarget(), 1, msg -> ServerBalance.LOGGER.info("[BOOK-TEST] screenshot: {}", msg.getString()));
        }
        if (ticks > 110 && !filled) throw new IllegalStateException("[BOOK-TEST] recipe row not found");
    }
    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        if (joined) Minecraft.getInstance().stop();
    }
}
