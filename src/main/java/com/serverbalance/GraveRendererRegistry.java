package com.serverbalance;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.registries.DependentDeferredRegister;

/**
 * Регистрация рендерера гробницы — только на клиенте.
 * Вызывается из ServerBalance в ветке Dist.CLIENT, чтобы dedicated-сервер
 * не загружал клиентские классы.
 */
public final class GraveRendererRegistry {

    private static final DependentDeferredRegister.EntityRenderers ENTITY_RENDERERS =
            DependentDeferredRegister.createEntityRenderers(ServerBalance.MODID);

    static {
        ENTITY_RENDERERS.registerRenderer(ServerBalance.GRAVE, GraveEntityRenderer::new);
    }

    private GraveRendererRegistry() {
    }

    public static void register(IEventBus modBus) {
        ENTITY_RENDERERS.register(modBus);
    }
}
