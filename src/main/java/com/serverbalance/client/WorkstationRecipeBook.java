package com.serverbalance.client;

import com.serverbalance.mixin.AbstractContainerScreenAccessor;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.BrewingStandScreen;
import net.minecraft.client.gui.screens.inventory.StonecutterScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.StonecutterMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeMap;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RecipesReceivedEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

/** A small vanilla-styled, searchable workstation book; never creates items locally. */
public final class WorkstationRecipeBook {
    private RecipeMap recipes = RecipeMap.EMPTY;
    private final Map<Screen, Panel> panels = new WeakHashMap<>();
    private static final int WIDTH = 150;
    private static final int ROWS = 5;

    @SubscribeEvent
    public void onRecipes(RecipesReceivedEvent event) {
        recipes = event.getRecipeMap();
        com.serverbalance.ServerBalance.LOGGER.info("recipe_book: received {} brewing, {} saw recipes", recipes.byType(net.minecraft.world.item.crafting.RecipeType.BREWING).size(), recipes.byType(net.minecraft.world.item.crafting.RecipeType.STONECUTTING).size());
        panels.values().forEach(p -> p.rebuild());
    }

    @SubscribeEvent
    public void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        recipes = RecipeMap.EMPTY;
        panels.clear();
    }

    @SubscribeEvent
    public void onInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof BrewingStandScreen)
                && !(event.getScreen() instanceof StonecutterScreen)) return;
        var screen = (AbstractContainerScreen<?>) event.getScreen();
        var panel = new Panel(screen, event);
        panels.clear();
        panels.put(screen, panel);
    }

    /** Route panel clicks before the container: a narrow GUI must not click through to slots. */
    @SubscribeEvent
    public void onMouse(ScreenEvent.MouseButtonPressed.Pre event) {
        Panel panel = panels.get(event.getScreen());
        if (panel == null || !panel.open) return;
        var mouse = event.getMouseButtonEvent();
        if (mouse.x() < panel.x || mouse.x() >= panel.x + WIDTH
                || mouse.y() < panel.y || mouse.y() >= panel.y + 170) return;
        for (AbstractWidget widget : panel.widgets) {
            if (widget.isVisible() && widget.active && widget.mouseClicked(mouse, event.isDoubleClick())) {
                event.getScreen().setFocused(widget);
                break;
            }
        }
        event.setCanceled(true);
    }

    @SubscribeEvent
    public void onKey(ScreenEvent.KeyPressed.Pre event) {
        Panel panel = panels.get(event.getScreen());
        if (panel == null || !panel.open || !panel.search.isFocused()) return;
        if (event.getKeyEvent().key() == 256) {
            panel.search.setFocused(false);
        } else {
            panel.search.keyPressed(event.getKeyEvent());
        }
        // Do not interpret E/number keys as close-inventory/hotbar actions while searching.
        event.setCanceled(true);
    }

    @SubscribeEvent
    public void onForeground(ScreenEvent.Render.Foreground event) {
        Panel panel = panels.get(event.getScreen());
        if (panel != null && panel.open) panel.refreshAvailability();
    }

    private final class Panel {
        final AbstractContainerScreen<?> screen;
        final boolean brewing;
        final int x, y;
        final List<AbstractWidget> widgets = new ArrayList<>();
        final List<RowButton> rows = new ArrayList<>();
        List<WorkstationRecipes.Entry> all = List.of();
        List<WorkstationRecipes.Entry> filtered = List.of();
        EditBox search;
        Button available, previous, next;
        boolean open, craftableOnly;
        int page;

        Panel(AbstractContainerScreen<?> screen, ScreenEvent.Init.Post event) {
            this.screen = screen;
            brewing = screen instanceof BrewingStandScreen;
            var position = (AbstractContainerScreenAccessor) screen;
            int left = position.serverbalance$getLeftPos();
            x = Math.max(2, left - WIDTH - 6);
            y = Math.max(2, Math.min(position.serverbalance$getTopPos(), screen.height - 172));
            // Own button remains inside the container and away from fuel/bottle slots.
            var toggle = new net.minecraft.client.gui.components.ImageButton(left + 5,
                    position.serverbalance$getTopPos() + (brewing ? 61 : 50), 20, 18,
                    net.minecraft.client.gui.screens.recipebook.RecipeBookComponent.RECIPE_BUTTON_SPRITES, b -> {
                open = !open;
                widgets.forEach(w -> w.setVisible(open));
                if (open) rebuild(); else search.setFocused(false);
            }, Component.translatable("bal.book.open"));
            toggle.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("bal.book.open")));
            event.addListener(toggle);

            var background = new Button(x, y, WIDTH, 170, Component.empty(), b -> {}, supplier -> supplier.get()) {
                @Override protected void extractContents(GuiGraphicsExtractor g) {
                    g.fill(x, y, x + WIDTH, y + 170, 0xFF373737);
                    g.fill(x + 1, y + 1, x + WIDTH - 1, y + 169, 0xFFC6C6C6);
                    g.text(Minecraft.getInstance().font,
                            Component.translatable(brewing ? "bal.book.brewing" : "bal.book.saw"), x + 7, y + 6, 0xFF303030, false);
                    g.text(Minecraft.getInstance().font, (page + 1) + "/" + pages(), x + 62, y + 154, 0xFF303030, false);
                }
            };
            background.active = false;
            add(background, event);
            add(Button.builder(Component.literal("x"), b -> {
                open = false;
                widgets.forEach(w -> w.setVisible(false));
                search.setFocused(false);
            }).bounds(x + 130, y + 3, 16, 15).build(), event);
            search = new EditBox(Minecraft.getInstance().font, x + 6, y + 24, 98, 16,
                    Component.translatable("bal.book.search"));
            search.setMaxLength(80);
            search.setHint(Component.translatable("bal.book.search"));
            search.setResponder(value -> { page = 0; filter(); });
            add(search, event);
            available = Button.builder(Component.literal("*"), b -> {
                craftableOnly = !craftableOnly;
                available.setMessage(Component.literal(craftableOnly ? "+" : "*"));
                page = 0;
                filter();
            }).bounds(x + 111, y + 23, 33, 18).tooltip(Component.translatable("bal.book.filter")).build();
            add(available, event);
            for (int i = 0; i < ROWS; i++) {
                RowButton row = new RowButton(this, x + 6, y + 44 + i * 21);
                rows.add(row);
                add(row, event);
            }
            previous = Button.builder(Component.literal("<"), b -> { page = Math.max(0, page - 1); updateRows(); })
                    .bounds(x + 7, y + 151, 28, 16).build();
            next = Button.builder(Component.literal(">"), b -> { page = Math.min(pages() - 1, page + 1); updateRows(); })
                    .bounds(x + 115, y + 151, 28, 16).build();
            add(previous, event);
            add(next, event);
            rebuild();
        }

        void add(AbstractWidget widget, ScreenEvent.Init.Post event) {
            widget.setVisible(false);
            widgets.add(widget);
            event.addListener(widget);
        }
        void rebuild() {
            var level = Minecraft.getInstance().level;
            all = level == null ? List.of() : WorkstationRecipes.build(recipes, level, brewing);
            com.serverbalance.ServerBalance.LOGGER.debug("recipe_book: guide has {} entries", all.size());
            filter();
        }
        void filter() {
            filtered = all.stream().filter(e -> e.matches(search.getValue()))
                    .filter(e -> !craftableOnly || canFill(e)).toList();
            page = Math.min(page, pages() - 1);
            updateRows();
        }
        void refreshAvailability() {
            if (craftableOnly) filter();
        }
        int pages() { return Math.max(1, (filtered.size() + ROWS - 1) / ROWS); }
        void updateRows() {
            for (int i = 0; i < ROWS; i++) {
                int index = page * ROWS + i;
                rows.get(i).entry = index < filtered.size() ? filtered.get(index) : null;
                rows.get(i).active = index < filtered.size();
            }
            if (previous != null) previous.active = page > 0;
            if (next != null) next.active = page + 1 < pages();
        }
        boolean has(Predicate<ItemStack> predicate) {
            var slots = screen.getMenu().slots;
            for (int i = 0; i < slots.size(); i++) {
                if (!brewing && i == 1) continue; // Result is a preview, not owned inventory.
                if (predicate.test(slots.get(i).getItem())) return true;
            }
            return false;
        }
        boolean canFill(WorkstationRecipes.Entry entry) {
            return has(entry.acceptsInput()) && (!brewing || has(entry.acceptsReagent()));
        }
        void fill(WorkstationRecipes.Entry entry) {
            var mc = Minecraft.getInstance();
            if (mc.player == null || mc.gameMode == null || !screen.getMenu().getCarried().isEmpty()) return;
            if (brewing) {
                for (int slot = 0; slot < 4; slot++) {
                    ItemStack present = screen.getMenu().getSlot(slot).getItem();
                    if (!present.isEmpty() && !(slot == 3 ? entry.acceptsReagent() : entry.acceptsInput()).test(present)) {
                        mc.player.sendOverlayMessage(Component.translatable("bal.book.clear_slots"));
                        return;
                    }
                }
                for (int bottle = 0; bottle < 3; bottle++) putOne(bottle, 5, entry.acceptsInput());
                putOne(3, 5, entry.acceptsReagent());
                putOne(4, 5, stack -> stack.is(Items.BLAZE_POWDER));
            } else {
                putOne(0, 2, entry.acceptsInput());
                if (screen.getMenu() instanceof StonecutterMenu menu && mc.level != null) {
                    var options = menu.getVisibleRecipes().entries();
                    var context = SlotDisplayContext.fromLevel(mc.level);
                    for (int i = 0; i < options.size(); i++) {
                        ItemStack output = options.get(i).recipe().optionDisplay().resolveForFirstStack(context);
                        if (ItemStack.isSameItemSameComponents(output, entry.output())) {
                            mc.gameMode.handleInventoryButtonClick(menu.containerId, i);
                            break;
                        }
                    }
                }
            }
        }
        void putOne(int destination, int inventoryStart, Predicate<ItemStack> predicate) {
            var mc = Minecraft.getInstance();
            var menu = screen.getMenu();
            // Never replace a different ingredient or pick anything up from the machine.
            if (!menu.getSlot(destination).getItem().isEmpty()) return;
            for (int i = inventoryStart; i < menu.slots.size(); i++) {
                ItemStack stack = menu.getSlot(i).getItem();
                if (!predicate.test(stack) || !menu.getSlot(destination).mayPlace(stack)) continue;
                mc.gameMode.handleContainerInput(menu.containerId, i, 0, ContainerInput.PICKUP, mc.player);
                mc.gameMode.handleContainerInput(menu.containerId, destination, 1, ContainerInput.PICKUP, mc.player);
                if (!menu.getCarried().isEmpty()) {
                    mc.gameMode.handleContainerInput(menu.containerId, i, 0, ContainerInput.PICKUP, mc.player);
                }
                return;
            }
        }
    }

    private static final class RowButton extends Button {
        final Panel panel;
        WorkstationRecipes.Entry entry;
        RowButton(Panel panel, int x, int y) {
            super(x, y, 138, 20, Component.translatable("bal.book.fill"), b -> {
                RowButton row = (RowButton) b;
                if (row.entry != null) row.panel.fill(row.entry);
            }, supplier -> supplier.get());
            this.panel = panel;
        }
        @Override protected void extractContents(GuiGraphicsExtractor g) {
            int x = getX(), y = getY();
            g.fill(x, y, x + getWidth(), y + getHeight(), (isHovered() || isFocused()) ? 0xFFEEEEEE : 0xFF8B8B8B);
            if (entry == null) return;
            long cycle = System.currentTimeMillis() / 1200L;
            ItemStack input = entry.inputs().get((int) (cycle % entry.inputs().size()));
            drawItem(g, input, x + 5, y + 2);
            if (!entry.reagents().isEmpty()) {
                g.text(Minecraft.getInstance().font, "+", x + 27, y + 6, 0xFF303030, false);
                drawItem(g, entry.reagents().get((int) (cycle % entry.reagents().size())), x + 40, y + 2);
            }
            g.text(Minecraft.getInstance().font, "->", x + 65, y + 6, 0xFF303030, false);
            drawItem(g, entry.output(), x + 90, y + 2);
            if (entry.output().getCount() > 1) {
                g.text(Minecraft.getInstance().font, "x" + entry.output().getCount(), x + 109, y + 6, 0xFF303030, false);
            }
        }
        void drawItem(GuiGraphicsExtractor g, ItemStack stack, int x, int y) {
            g.item(stack, x, y);
            if (g.mouseX() >= x && g.mouseX() < x + 16 && g.mouseY() >= y && g.mouseY() < y + 16) {
                g.setTooltipForNextFrame(Minecraft.getInstance().font, stack, g.mouseX(), g.mouseY());
            }
        }
    }
}
