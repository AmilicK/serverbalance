package com.serverbalance;

import java.util.Map;
import org.joml.Matrix4f;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.player.PlayerModel;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.Identifier;

/**
 * Отрисовка гробницы: модель Стива, лежащего на полу, с неймтегом имени игрока.
 * Подсветка сквозь стены задаётся на сущности (setGlowingTag).
 */
public class GraveEntityRenderer extends LivingEntityRenderer<GraveEntity, AvatarRenderState, PlayerModel> {

    private static final ModelLayerLocation LAYER = new ModelLayerLocation(
            Identifier.fromNamespaceAndPath(ServerBalance.MODID, "grave"), "main");

    public GraveEntityRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, createModel(ctx), 0.5f);
    }

    private static PlayerModel createModel(EntityRendererProvider.Context ctx) {
        EntityModelSet set = new EntityModelSet(Map.of(LAYER, LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, false), 64, 64)));
        ModelPart root = set.bakeLayer(LAYER);
        return new PlayerModel(root, false);
    }

    @Override
    public AvatarRenderState createRenderState() {
        return new AvatarRenderState();
    }

    @Override
    public Identifier getTextureLocation(AvatarRenderState state) {
        return DefaultPlayerSkin.getDefaultTexture();
    }

    @Override
    public void submit(AvatarRenderState state, PoseStack stack,
                       SubmitNodeCollector collector, CameraRenderState camera) {
        stack.pushPose();
        // Ложим Стив на пол: поворот на 90 градусов вокруг оси X.
        stack.mulPose(new Matrix4f().rotateX((float) Math.toRadians(-90.0), new Matrix4f()));
        super.submit(state, stack, collector, camera);
        stack.popPose();
    }
}
