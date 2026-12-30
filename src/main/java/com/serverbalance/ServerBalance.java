package com.serverbalance;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import com.serverbalance.mixin.LavaAirSupplyMixin;
import com.serverbalance.beacon.BeaconPotionAccess;
import com.serverbalance.beacon.BeaconPotionItemHandler;
import com.serverbalance.ChunkSpawnLimit;
import com.serverbalance.ChunkSpawnLimitEvents;
import com.serverbalance.EndOreBlock;
import com.serverbalance.EndOreFeature;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityTypes;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.slf4j.Logger;

@Mod(ServerBalance.MODID)
public class ServerBalance {
    public static final String MODID = "serverbalance";
    public static final Logger LOGGER = LogUtils.getLogger();

    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MODID);
    public static final DeferredRegister<MobEffect> EFFECTS = DeferredRegister.create(Registries.MOB_EFFECT, MODID);
    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, MODID);
    public static final DeferredRegister<MapCodec<? extends Feature>> FEATURE_TYPES =
            DeferredRegister.create(Registries.FEATURE_TYPE, MODID);
    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(Registries.ENTITY_TYPE, MODID);
    public static final DeferredHolder<MapCodec<? extends Feature>, MapCodec<? extends Feature>> LIMINAL_DECOR =
            FEATURE_TYPES.register("liminal_decor", () -> LiminalDecorFeature.CODEC);

    public static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(Registries.BLOCK, MODID);

    public static final DeferredHolder<Block, Block> END_ORE = BLOCKS.register("end_ore",
            () -> new EndOreBlock(BlockBehaviour.Properties.of()
                    .strength(6.0F, 1200.0F)
                    .sound(BlockSoundSets.STONE)
                    .requiresCorrectToolForDrops()
            ));

    public static final DeferredHolder<MapCodec<? extends Feature>, MapCodec<? extends Feature>> END_ORE_FEATURE =
            FEATURE_TYPES.register("end_ore", () -> EndOreFeature.CODEC);

    public static final DeferredHolder<EntityType<?>, EntityType<GraveEntity>> GRAVE = ENTITY_TYPES.register("grave",
            () -> EntityType.Builder.of(GraveEntity::new, net.minecraft.world.entity.MobCategory.MISC)
                    .sized(0.6F, 1.8F)
                    .fireImmune()
                    .noSummon()
                    .build(ResourceKey.create(Registries.ENTITY_TYPE,
                            Identifier.fromNamespaceAndPath(MODID, "grave"))));

    public static final DeferredItem<Item> ALCHEMIST_BELT = ITEMS.registerItem("alchemist_belt", Item::new,
            props -> props.stacksTo(1).rarity(Rarity.UNCOMMON)
                    .component(DataComponents.EQUIPPABLE, Equippable.builder(EquipmentSlot.LEGS)
                            .setEquipSound(SoundEvents.ARMOR_EQUIP_LEATHER)
                            .setDamageOnHurt(false)
                            .build()));

    public static final DeferredItem<Item> END_ORE_ITEM = ITEMS.register("end_ore",
            () -> new net.minecraft.world.item.BlockItem(END_ORE.get(),
                    new Item.Properties().stacksTo(64)));

    public static final DeferredHolder<MobEffect, MobEffect> ANTI_TELEPORT = EFFECTS.register("anti_teleport",
            () -> new MobEffect(MobEffectCategory.BENEFICIAL, 0x8A5CFF) {});
    public static final DeferredHolder<MobEffect, MobEffect> ANTI_WITHER = EFFECTS.register("anti_wither",
            () -> new MobEffect(MobEffectCategory.BENEFICIAL, 0xE8D36A) {});
    public static final DeferredHolder<MobEffect, MobEffect> MENDING = EFFECTS.register("mending",
            () -> new MobEffect(MobEffectCategory.BENEFICIAL, 0x7ED27E) {});
    /** Visibility of the alchemy toxicity level (amplifier = level - 1, max 99 => 100 levels). */
    public static final DeferredHolder<MobEffect, MobEffect> TOXICITY_EFFECT = EFFECTS.register("toxicity",
            () -> new MobEffect(MobEffectCategory.HARMFUL, 0x6AAA48) {});
    /** Totem sickness: shown while the totem is on cooldown (icon: totem with red eyes). */
    public static final DeferredHolder<MobEffect, MobEffect> TOTEM_SICKNESS = EFFECTS.register("totem_sickness",
            () -> new MobEffect(MobEffectCategory.HARMFUL, 0xD72323) {});

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Long>> TOTEM_READY_AT = ATTACHMENTS.register(
            "totem_ready_at",
            () -> AttachmentType.builder(() -> 0L).serialize(Codec.LONG.fieldOf("value")).copyOnDeath().build());
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Long>> LAST_SLEEP_AT = ATTACHMENTS.register(
            "last_sleep_at",
            () -> AttachmentType.builder(() -> Long.MIN_VALUE).serialize(Codec.LONG.fieldOf("value")).copyOnDeath().build());
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Double>> TOXICITY = ATTACHMENTS.register(
            "toxicity",
            () -> AttachmentType.builder(() -> 0.0).serialize(Codec.DOUBLE.fieldOf("value")).copyOnDeath().build());

    /** Keys used inside the vanilla minecraft:custom_data component. */
    public static final String TAG_UPGRADED_SHIELD = "serverbalance_upgraded_shield";

    public ServerBalance(IEventBus modBus, ModContainer container) {
        ITEMS.register(modBus);
        ENTITY_TYPES.register(modBus);
        BLOCKS.register(modBus);
        modBus.addListener(this::registerCapabilities);
        modBus.addListener(this::onEntityAttributeCreation);
        EFFECTS.register(modBus);
        ATTACHMENTS.register(modBus);
        FEATURE_TYPES.register(modBus);

        NeoForge.EVENT_BUS.register(new BalanceCommands());
        NeoForge.EVENT_BUS.register(new CombatEvents());
        NeoForge.EVENT_BUS.register(new SleepEvents());
        NeoForge.EVENT_BUS.register(new ElytraEvents());
        NeoForge.EVENT_BUS.register(new AlchemyEvents());
        NeoForge.EVENT_BUS.register(new BossEvents());
        NeoForge.EVENT_BUS.register(new NetherEvents());
        NeoForge.EVENT_BUS.register(new ShieldCooldownEvents());
        NeoForge.EVENT_BUS.register(new EndVoidRescueEvents());
        NeoForge.EVENT_BUS.register(new GraveEvents());
        NeoForge.EVENT_BUS.register(new HallucinationEvents());
        NeoForge.EVENT_BUS.register(new MendingEvents());
        NeoForge.EVENT_BUS.register(new DropsEvents());
        NeoForge.EVENT_BUS.register(new CollectiveDifficultyEvents());
        NeoForge.EVENT_BUS.register(new TorchMobEvents());
        NeoForge.EVENT_BUS.register(new BlockCheeseEvents());
        NeoForge.EVENT_BUS.register(new RicochetEvents());
        NeoForge.EVENT_BUS.register(new ChunkSpawnLimitEvents());
        NeoForge.EVENT_BUS.register(ChunkSpawnLimit.get());
        NeoForge.EVENT_BUS.register(new PearlClipGuardEvents());
        NeoForge.EVENT_BUS.register(new RiptideExhaustionEvents());
        NeoForge.EVENT_BUS.register(new VillagerPoiCleanup());
        NeoForge.EVENT_BUS.register(new GhostBlockResync());
        NeoForge.EVENT_BUS.register(new LavaAirSupplyMixin());
        NeoForge.EVENT_BUS.register(new CrowdEvents());
        NeoForge.EVENT_BUS.register(new PoorSleepEvents());
        NeoForge.EVENT_BUS.register(new VillagerLifeGate());
        NeoForge.EVENT_BUS.register(this);
        // Server-side: invisibility armor (works only on logical server) + update checker.
        NeoForge.EVENT_BUS.register(new InvisibilityArmorEvents());
        NeoForge.EVENT_BUS.register(new UpdateChecker());
        // Beacon potion HUD is drawn client-side only. The guard keeps BeaconHudRenderer
        // (and the client classes it references) from ever loading on a dedicated server.
        if (FMLEnvironment.getDist() == Dist.CLIENT) {
            NeoForge.EVENT_BUS.register(new BeaconHudRenderer());
            NeoForge.EVENT_BUS.register(new PouchTooltipEvent());
            GraveRendererRegistry.register(modBus);
        }
        NeoForge.EVENT_BUS.register(new WanderingTraderBuying());
    }

    public void onEntityAttributeCreation(EntityAttributeCreationEvent event) {
        event.put(ServerBalance.GRAVE.get(), net.minecraft.world.entity.LivingEntity.createLivingAttributes()
                .add(Attributes.MAX_HEALTH, 20.0D)
                .build());
    }

    private void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.Item.BLOCK, BlockEntityTypes.BEACON, (beacon, side) ->
                beacon instanceof BeaconPotionAccess access ? new BeaconPotionItemHandler(access) : null);
    }

    @SubscribeEvent
    public void onServerAboutToStart(ServerAboutToStartEvent event) {
        BalanceConfig.load(event.getServer());
        ChunkSpawnLimit.load(event.getServer(),
                BalanceConfig.bool("chunk_spawn_limit", "enabled"),
                BalanceConfig.integer("chunk_spawn_limit", "kills_per_day"),
                BalanceConfig.integer("chunk_spawn_limit", "block_days"),
                BalanceConfig.integer("chunk_spawn_limit", "radius_chunks"));
        LOGGER.info("Server Balance config loaded from {}", event.getServer().getWorldPath(
                net.minecraft.world.level.storage.LevelResource.ROOT).resolve("serverbalance.json"));
    }

    @SubscribeEvent
    public void onServerStarted(ServerStartedEvent event) {
        BalanceConfig.ensureLoaded(event.getServer());
        long recipes = event.getServer().getRecipeManager().getRecipes().stream()
                .filter(holder -> holder.id().identifier().getNamespace().equals(MODID))
                .count();
        LOGGER.info("Server Balance active: {} modules, {} recipes", BalanceConfig.modules().size(), recipes);
    }

    @SubscribeEvent
    public void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        PlayerState.remove(event.getEntity());
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers for vanilla custom_data based markers (no custom component registry needed)
    // ---------------------------------------------------------------------------------------------

    public static CompoundTag customTag(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? new CompoundTag() : data.copyTag();
    }

    public static boolean hasCustomFlag(ItemStack stack, String key) {
        return stack.get(DataComponents.CUSTOM_DATA) != null && customTag(stack).getBooleanOr(key, false);
    }

    public static void setCustomFlag(ItemStack stack, String key, boolean value) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putBoolean(key, value));
    }

    public static final class PlayerState {
        public long shieldRaiseTick = -1L;
        public boolean shieldUsing;
        public boolean pendingTotemDeath;
        public int elytraFlightTicks;
        public int elytraRainTicks;
        public boolean wasGliding;
        public int netherTicks;
        public boolean pendingXpRepair;
        public long lastRespawnAt = Long.MIN_VALUE;

        private static final java.util.Map<UUID, PlayerState> STATES = new java.util.HashMap<>();

        public static PlayerState of(net.minecraft.world.entity.player.Player player) {
            return STATES.computeIfAbsent(player.getUUID(), id -> new PlayerState());
        }

        public static void remove(net.minecraft.world.entity.player.Player player) {
            STATES.remove(player.getUUID());
        }
    }
}
