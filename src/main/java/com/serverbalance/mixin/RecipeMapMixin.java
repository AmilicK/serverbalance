package com.serverbalance.mixin;

import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeMap;
import net.minecraft.world.item.crafting.RecipeType;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Убирает из верстака ванильные рецепты ступеней, заборов, калиток, кнопок и
 * нажимных плит. Список зашит прямо в код (BANNED[]): в dev-окружении NeoForge
 * отдаёт ресурсы мода мимо загрузчика, в который смёржен миксин, поэтому
 * getResourceAsStream для assets/serverbalance/banned_crafting_recipes.json
 * там возвращает null и бан молча не применялся. JSON-файл остаётся исходником
 * генератора скрипта и справочной копией списка.
 * Фильтрация на уровне RecipeMap, поэтому верстак, книга рецептов, поиск и /recipe
 * видят согласованный набор: запрет не оставляет «призраков» в книге рецептов.
 */
@Mixin(RecipeMap.class)
public abstract class RecipeMapMixin {
    private static final Logger LOGGER = LogUtils.getLogger();

    private static final String[] BANNED = {
        "minecraft:acacia_button",
        "minecraft:acacia_door",
        "minecraft:acacia_fence",
        "minecraft:acacia_fence_gate",
        "minecraft:acacia_pressure_plate",
        "minecraft:acacia_stairs",
        "minecraft:andesite_stairs",
        "minecraft:bamboo_button",
        "minecraft:bamboo_door",
        "minecraft:bamboo_fence",
        "minecraft:bamboo_fence_gate",
        "minecraft:bamboo_mosaic_stairs",
        "minecraft:bamboo_pressure_plate",
        "minecraft:bamboo_stairs",
        "minecraft:birch_button",
        "minecraft:birch_door",
        "minecraft:birch_fence",
        "minecraft:birch_fence_gate",
        "minecraft:birch_pressure_plate",
        "minecraft:birch_stairs",
        "minecraft:black_concrete_stairs",
        "minecraft:black_wool_stairs",
        "minecraft:blackstone_stairs",
        "minecraft:blue_concrete_stairs",
        "minecraft:blue_wool_stairs",
        "minecraft:brick_stairs",
        "minecraft:brown_concrete_stairs",
        "minecraft:brown_wool_stairs",
        "minecraft:calcite_stairs",
        "minecraft:cherry_button",
        "minecraft:cherry_door",
        "minecraft:cherry_fence",
        "minecraft:cherry_fence_gate",
        "minecraft:cherry_pressure_plate",
        "minecraft:cherry_stairs",
        "minecraft:cinnabar_brick_stairs",
        "minecraft:cinnabar_stairs",
        "minecraft:cobbled_deepslate_stairs",
        "minecraft:cobblestone_stairs",
        "minecraft:copper_door",
        "minecraft:crimson_button",
        "minecraft:crimson_door",
        "minecraft:crimson_fence",
        "minecraft:crimson_fence_gate",
        "minecraft:crimson_pressure_plate",
        "minecraft:crimson_stairs",
        "minecraft:cut_copper_stairs",
        "minecraft:cyan_concrete_stairs",
        "minecraft:cyan_wool_stairs",
        "minecraft:dark_oak_button",
        "minecraft:dark_oak_door",
        "minecraft:dark_oak_fence",
        "minecraft:dark_oak_fence_gate",
        "minecraft:dark_oak_pressure_plate",
        "minecraft:dark_oak_stairs",
        "minecraft:dark_prismarine_stairs",
        "minecraft:deepslate_brick_stairs",
        "minecraft:deepslate_tile_stairs",
        "minecraft:diorite_stairs",
        "minecraft:end_stone_brick_stairs",
        "minecraft:exposed_cut_copper_stairs",
        "minecraft:granite_stairs",
        "minecraft:gray_concrete_stairs",
        "minecraft:gray_wool_stairs",
        "minecraft:green_concrete_stairs",
        "minecraft:green_wool_stairs",
        "minecraft:iron_door",
        "minecraft:jungle_button",
        "minecraft:jungle_door",
        "minecraft:jungle_fence",
        "minecraft:jungle_fence_gate",
        "minecraft:jungle_pressure_plate",
        "minecraft:jungle_stairs",
        "minecraft:light_blue_concrete_stairs",
        "minecraft:light_blue_wool_stairs",
        "minecraft:light_gray_concrete_stairs",
        "minecraft:light_gray_wool_stairs",
        "minecraft:lime_concrete_stairs",
        "minecraft:lime_wool_stairs",
        "minecraft:magenta_concrete_stairs",
        "minecraft:magenta_wool_stairs",
        "minecraft:mangrove_button",
        "minecraft:mangrove_door",
        "minecraft:mangrove_fence",
        "minecraft:mangrove_fence_gate",
        "minecraft:mangrove_pressure_plate",
        "minecraft:mangrove_stairs",
        "minecraft:mossy_cobblestone_stairs",
        "minecraft:mossy_stone_brick_stairs",
        "minecraft:mud_brick_stairs",
        "minecraft:nether_brick_fence",
        "minecraft:nether_brick_stairs",
        "minecraft:oak_button",
        "minecraft:oak_door",
        "minecraft:oak_fence",
        "minecraft:oak_fence_gate",
        "minecraft:oak_pressure_plate",
        "minecraft:oak_stairs",
        "minecraft:orange_concrete_stairs",
        "minecraft:orange_wool_stairs",
        "minecraft:oxidized_cut_copper_stairs",
        "minecraft:packed_ice_brick_stairs",
        "minecraft:pale_oak_button",
        "minecraft:pale_oak_door",
        "minecraft:pale_oak_fence",
        "minecraft:pale_oak_fence_gate",
        "minecraft:pale_oak_pressure_plate",
        "minecraft:pale_oak_stairs",
        "minecraft:pink_concrete_stairs",
        "minecraft:pink_wool_stairs",
        "minecraft:polished_andesite_stairs",
        "minecraft:polished_blackstone_brick_stairs",
        "minecraft:polished_blackstone_button",
        "minecraft:polished_blackstone_pressure_plate",
        "minecraft:polished_blackstone_stairs",
        "minecraft:polished_calcite_brick_stairs",
        "minecraft:polished_calcite_stairs",
        "minecraft:polished_cinnabar_stairs",
        "minecraft:polished_deepslate_stairs",
        "minecraft:polished_diorite_stairs",
        "minecraft:polished_granite_stairs",
        "minecraft:polished_sulfur_stairs",
        "minecraft:polished_tuff_stairs",
        "minecraft:poplar_button",
        "minecraft:poplar_door",
        "minecraft:poplar_fence",
        "minecraft:poplar_fence_gate",
        "minecraft:poplar_pressure_plate",
        "minecraft:poplar_stairs",
        "minecraft:prismarine_brick_stairs",
        "minecraft:prismarine_stairs",
        "minecraft:purple_concrete_stairs",
        "minecraft:purple_wool_stairs",
        "minecraft:purpur_stairs",
        "minecraft:quartz_stairs",
        "minecraft:red_concrete_stairs",
        "minecraft:red_nether_brick_stairs",
        "minecraft:red_sandstone_stairs",
        "minecraft:red_wool_stairs",
        "minecraft:resin_brick_stairs",
        "minecraft:sandstone_stairs",
        "minecraft:smooth_quartz_stairs",
        "minecraft:smooth_red_sandstone_stairs",
        "minecraft:smooth_sandstone_stairs",
        "minecraft:snow_brick_stairs",
        "minecraft:spruce_button",
        "minecraft:spruce_door",
        "minecraft:spruce_fence",
        "minecraft:spruce_fence_gate",
        "minecraft:spruce_pressure_plate",
        "minecraft:spruce_stairs",
        "minecraft:stone_brick_stairs",
        "minecraft:stone_button",
        "minecraft:stone_pressure_plate",
        "minecraft:stone_stairs",
        "minecraft:sulfur_brick_stairs",
        "minecraft:sulfur_stairs",
        "minecraft:tuff_brick_stairs",
        "minecraft:tuff_stairs",
        "minecraft:warped_button",
        "minecraft:warped_door",
        "minecraft:warped_fence",
        "minecraft:warped_fence_gate",
        "minecraft:warped_pressure_plate",
        "minecraft:warped_stairs",
        "minecraft:waxed_cut_copper_stairs",
        "minecraft:waxed_exposed_cut_copper_stairs",
        "minecraft:waxed_oxidized_cut_copper_stairs",
        "minecraft:waxed_weathered_cut_copper_stairs",
        "minecraft:weathered_cut_copper_stairs",
        "minecraft:white_concrete_stairs",
        "minecraft:white_wool_stairs",
        "minecraft:yellow_concrete_stairs",
        "minecraft:yellow_wool_stairs"
    };

    private static final Set<ResourceKey<Recipe<?>>> SERVERBALANCE$banned = loadBanned();

    private static Set<ResourceKey<Recipe<?>>> loadBanned() {
        Set<ResourceKey<Recipe<?>>> set = new HashSet<>(BANNED.length * 2);
        try {
            for (String key : BANNED) {
                int sep = key.indexOf(':');
                if (sep <= 0) {
                    continue;
                }
                set.add(ResourceKey.create(Registries.RECIPE,
                        Identifier.fromNamespaceAndPath(key.substring(0, sep), key.substring(sep + 1))));
            }
        } catch (Exception e) {
            LOGGER.warn("serverbalance: не удалось собрать список банов верстака", e);
        }
        LOGGER.info("serverbalance: рецептов верстака запрещено: {}", set.size());
        return set;
    }

    private static boolean serverbalance$isBanned(RecipeHolder<?> holder) {
        return !SERVERBALANCE$banned.isEmpty() && SERVERBALANCE$banned.contains(holder.id());
    }

    @Inject(method = "values", at = @At("RETURN"), cancellable = true)
    private void serverbalance$filterValues(CallbackInfoReturnable<Collection<RecipeHolder<?>>> cir) {
        Collection<RecipeHolder<?>> original = cir.getReturnValue();
        if (original == null || original.isEmpty() || SERVERBALANCE$banned.isEmpty()) {
            return;
        }
        List<RecipeHolder<?>> kept = new ArrayList<>(original.size());
        boolean removed = false;
        for (RecipeHolder<?> holder : original) {
            if (serverbalance$isBanned(holder)) {
                removed = true;
            } else {
                kept.add(holder);
            }
        }
        if (removed) {
            cir.setReturnValue(kept);
        }
    }

    @Inject(method = "byType", at = @At("RETURN"), cancellable = true)
    private void serverbalance$filterByType(RecipeType<?> type,
            CallbackInfoReturnable<Collection<RecipeHolder<?>>> cir) {
        // Поиск крафта (getRecipesFor) идёт через byType — фильтруем здесь же.
        Collection<RecipeHolder<?>> original = cir.getReturnValue();
        if (original == null || original.isEmpty() || SERVERBALANCE$banned.isEmpty()) {
            return;
        }
        List<RecipeHolder<?>> kept = new ArrayList<>(original.size());
        boolean removed = false;
        for (RecipeHolder<?> holder : original) {
            if (serverbalance$isBanned(holder)) {
                removed = true;
            } else {
                kept.add(holder);
            }
        }
        if (removed) {
            cir.setReturnValue(kept);
        }
    }

    @Inject(method = "byKey", at = @At("RETURN"), cancellable = true)
    private void serverbalance$filterByKey(ResourceKey<Recipe<?>> key,
            CallbackInfoReturnable<RecipeHolder<?>> cir) {
        // Подсказки рецептов (recipe hints) не должны находить запрещённые.
        RecipeHolder<?> holder = cir.getReturnValue();
        if (holder != null && serverbalance$isBanned(holder)) {
            cir.setReturnValue(null);
        }
    }
}
