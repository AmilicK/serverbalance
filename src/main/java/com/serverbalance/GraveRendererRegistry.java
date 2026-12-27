package com.serverbalance;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.EntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.client.registries.DependentDeferredRegister;

/**
 * Регистрация рендерера гробницы — только на клиенте.
 * Класс загружается лишь внутри проверки Dist.CLIENT в ServerBalance, чтобы
 * dedicated-сервер не падал на отсутствие клиентских классов.
 */
public class GraveRendererRegistry {

    private static final DependentDeferredRegister<EntityType<?>, EntityRendererProvider<?>> CLIENT_RENDERERS =
            DependentDeferredRegister.createEntityRenderers(ServerBalance.MODID);

    static {
        EntityRendererProvider<GraveEntity> provider = new EntityRendererProvider<GraveEntity>() {
            @Override
            public GraveEntityRenderer create(EntityRendererProvider.Context ctx) {
                return new GraveEntityRenderer(ctx);
            }
        };
        CLIENT_RENDERERS.register(((Holder) ((EntityType) ServerBalance.GRAVE.get()).builtInRegistryHolder()), () -> provider);
    }

    public GraveRendererRegistry() {
        CLIENT_RENDERERS.register(NeoForge.EVENT_BUS);
    }
}
