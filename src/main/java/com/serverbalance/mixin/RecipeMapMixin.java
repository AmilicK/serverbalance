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
 * нажимных плит. Единый источник списка банов —
 * {@code assets/serverbalance/banned_crafting_recipes.json}, который
 * перегенерирует скрипт {@code gen_saw_recipes.py} из ванильных рецептов.
 * Список читается лениво (при первом запросе рецептов), когда ресурс-менеджер
 * уже доступен и на сервере, и на клиенте.
 * Фильтрация на уровне RecipeMap, поэтому верстак, книга рецептов, поиск и /recipe
 * видят согласованный набор: запрет не оставляет «призраков» в книге рецептов.
 */
@Mixin(RecipeMap.class)
public abstract class RecipeMapMixin {
    private static final Logger LOGGER = LogUtils.getLogger();

    private static final Set<ResourceKey<Recipe<?>>> SERVERBALANCE$banned = loadBanned();

    private static Set<ResourceKey<Recipe<?>>> loadBanned() {
        Set<ResourceKey<Recipe<?>>> result = new HashSet<>();
        for (String id : com.serverbalance.SawRecipeBans.IDS) {
            result.add(ResourceKey.create(Registries.RECIPE, Identifier.parse(id)));
        }
        LOGGER.info("serverbalance: crafting recipes disabled: {}", result.size());
        return Set.copyOf(result);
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