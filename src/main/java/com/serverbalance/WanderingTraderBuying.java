package com.serverbalance;

import java.util.List;
import java.util.Optional;
import java.util.Random;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.wanderingtrader.WanderingTrader;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

/**
 * Странствующий торговец теперь скупает у игрока мусор (гнилая плоть, паучий глаз,
 * кости, грязь, семена, песок, бамбук и т.п.) за изумруды или бревна.
 * Торговля random: 16–64 единиц мусора → 1 изумруд или 10–20 бревен случайного дерева.
 */
public class WanderingTraderBuying {

    private static final List<Item> JUNK_ITEMS = List.of(
            Items.ROTTEN_FLESH,
            Items.SPIDER_EYE,
            Items.BONE,
            Items.DIRT,
            Items.WHEAT_SEEDS,
            Items.PUMPKIN_SEEDS,
            Items.MELON_SEEDS,
            Items.BEETROOT_SEEDS,
            Items.SAND,
            Items.RED_SAND,
            Items.BAMBOO,
            Items.STRING,
            Items.GUNPOWDER,
            Items.WHEAT,
            Items.POTATO,
            Items.CARROT,
            Items.APPLE,
            Items.CACTUS
    );

    private static final List<Item> LOGS = List.of(
            Items.OAK_LOG,
            Items.SPRUCE_LOG,
            Items.BIRCH_LOG,
            Items.JUNGLE_LOG,
            Items.ACACIA_LOG,
            Items.DARK_OAK_LOG,
            Items.MANGROVE_LOG,
            Items.CHERRY_LOG,
            Items.PALE_OAK_LOG
    );

    private static final Random RANDOM = new Random();

    @SubscribeEvent
    public void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof WanderingTrader trader)) {
            return;
        }
        if (event.getLevel().isClientSide()) {
            return;
        }

        if (event.loadedFromDisk()) {
            return; // офферы уже сохранены в NBT торговца
        }
        if (trader.getPersistentData().getBoolean("sb:trader_offers_added").orElse(false)) {
            return;
        }
        MerchantOffers offers = trader.getOffers();
        if (offers == null) {
            return;
        }

        trader.getPersistentData().putBoolean("sb:trader_offers_added", true);
        for (Item junk : JUNK_ITEMS) {
            int qty = 16 + RANDOM.nextInt(49); // 16..64

            // Сделка А: мусор → 1 изумруд
            offers.add(new MerchantOffer(
                    new ItemCost(junk, qty),
                    Optional.empty(),
                    new ItemStack(Items.EMERALD, 1),
                    0, 12, 0, 0.0f
            ));

            // Сделка Б: мусор → 10–20 бревен случайного дерева
            Item log = LOGS.get(RANDOM.nextInt(LOGS.size()));
            int logQty = 10 + RANDOM.nextInt(11); // 10..20
            offers.add(new MerchantOffer(
                    new ItemCost(junk, qty),
                    Optional.empty(),
                    new ItemStack(log, logQty),
                    0, 12, 0, 0.0f
            ));
        }
    }
}