package com.serverbalance.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.crafting.BrewingRecipe;
import net.minecraft.world.item.crafting.PotionIngredient;
import net.minecraft.world.item.crafting.RecipeMap;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;
import net.minecraft.world.level.Level;

/** Display models derived only from recipes synchronized by the server. */
public final class WorkstationRecipes {
    private WorkstationRecipes() {}

    public record Entry(List<ItemStack> inputs, List<ItemStack> reagents, ItemStack output,
                        Predicate<ItemStack> acceptsInput, Predicate<ItemStack> acceptsReagent) {
        public Entry {
            inputs = List.copyOf(inputs);
            reagents = List.copyOf(reagents);
        }
        public boolean matches(String query) {
            String q = query.toLowerCase(java.util.Locale.ROOT);
            return q.isBlank() || output.getHoverName().getString().toLowerCase(java.util.Locale.ROOT).contains(q)
                    || inputs.stream().anyMatch(s -> s.getHoverName().getString().toLowerCase(java.util.Locale.ROOT).contains(q))
                    || reagents.stream().anyMatch(s -> s.getHoverName().getString().toLowerCase(java.util.Locale.ROOT).contains(q));
        }
    }

    public static List<Entry> build(RecipeMap map, Level level, boolean brewing) {
        List<Entry> entries = new ArrayList<>();
        if (brewing) {
            for (var holder : map.byType(RecipeType.BREWING)) {
                BrewingRecipe recipe = holder.value();
                List<ItemStack> inputs = expand(recipe.getInput(), level);
                List<ItemStack> reagents = expand(recipe.getReagent(), level);
                if (!inputs.isEmpty() && !reagents.isEmpty()) {
                    entries.add(new Entry(inputs, reagents, recipe.getOutput().create(),
                            recipe.getInput(), recipe.getReagent()));
                }
            }
        } else {
            var context = SlotDisplayContext.fromLevel(level);
            for (var entry : level.recipeAccess().stonecutterRecipes().entries()) {
                List<ItemStack> inputs = entry.input().items().map(h -> new ItemStack(h.value())).toList();
                ItemStack output = entry.recipe().optionDisplay().resolveForFirstStack(context);
                if (!inputs.isEmpty() && !output.isEmpty()) {
                    entries.add(new Entry(inputs, List.of(), output, entry.input(), stack -> false));
                }
            }
        }
        entries.sort(java.util.Comparator.comparing(e -> e.output().getHoverName().getString()));
        return List.copyOf(entries);
    }

    /** Potion predicates must retain potion components, not display plain water for every input. */
    public static List<ItemStack> expand(PotionIngredient ingredient, Level level) {
        List<ItemStack> result = new ArrayList<>();
        ingredient.ingredient().items().forEach(item -> {
            ItemStack plain = new ItemStack(item.value());
            boolean potionItem = plain.is(net.minecraft.world.item.Items.POTION)
                    || plain.is(net.minecraft.world.item.Items.SPLASH_POTION)
                    || plain.is(net.minecraft.world.item.Items.LINGERING_POTION);
            if (ingredient.potions().isEmpty() && !potionItem) {
                result.add(plain);
            } else {
                level.registryAccess().lookupOrThrow(Registries.POTION).listElements().forEach(potion -> {
                    ItemStack stack = plain.copy();
                    stack.set(DataComponents.POTION_CONTENTS, new PotionContents(potion));
                    if (ingredient.test(stack)) result.add(stack);
                });
            }
        });
        return List.copyOf(result);
    }
}
