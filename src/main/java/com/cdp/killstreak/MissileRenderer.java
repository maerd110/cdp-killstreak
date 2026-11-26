package com.cdp.killstreak;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

final class MissileRenderer extends EntityRenderer<AirToGroundMissile> {
    private static final SupportAircraftRenderer.Section[] HULL = {
        new SupportAircraftRenderer.Section(-.65f, .074f, .074f, 0),
        new SupportAircraftRenderer.Section(-.51f, .105f, .105f, 0),
        new SupportAircraftRenderer.Section(-.33f, .124f, .124f, 0),
        new SupportAircraftRenderer.Section(.29f, .124f, .124f, 0),
        new SupportAircraftRenderer.Section(.43f, .107f, .107f, 0),
        new SupportAircraftRenderer.Section(.54f, .075f, .075f, 0),
        new SupportAircraftRenderer.Section(.64f, .027f, .027f, 0),
        new SupportAircraftRenderer.Section(.67f, .012f, .012f, 0)
    };
    private final BlockRenderDispatcher blocks;

    MissileRenderer(EntityRendererProvider.Context context) {
        super(context);
        blocks = context.getBlockRenderDispatcher();
    }

    @Override public void render(AirToGroundMissile missile, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        if (DroneCamera.active() && StreakClient.remoteEntityId() == missile.getId()) return;
        pose.pushPose();
        pose.translate(0, 0.16, 0);
        pose.mulPose(Axis.YP.rotationDegrees(-yaw));
        pose.mulPose(Axis.XP.rotationDegrees(Mth.lerp(partialTick, missile.xRotO, missile.getXRot())));
        SupportAircraftRenderer.hull(pose, buffers.getBuffer(RenderType.debugQuads()), HULL, 0x899092, 16, 4, 7);
        part(pose, buffers, light, Blocks.YELLOW_CONCRETE, -0.126f, -0.126f, 0.22f, 0.252f, 0.252f, 0.09f);
        part(pose, buffers, light, Blocks.GRAY_CONCRETE, -0.27f, -0.02f, -0.51f, 0.54f, 0.04f, 0.17f);
        part(pose, buffers, light, Blocks.GRAY_CONCRETE, -0.02f, -0.27f, -0.51f, 0.04f, 0.54f, 0.17f);
        if (missile.engineStage() != 0) {
            new RewardMeshes(blocks, pose, buffers, light).lit(Blocks.ORANGE_CONCRETE, -.042f, -.042f, -.666f, .084f, .084f, .03f);
        }
        pose.popPose();
        super.render(missile, yaw, partialTick, pose, buffers, light);
    }

    private void part(PoseStack pose, MultiBufferSource buffers, int light, Block block,
                      float x, float y, float z, float width, float height, float length) {
        pose.pushPose();
        pose.translate(x, y, z);
        pose.scale(width, height, length);
        blocks.renderSingleBlock(block.defaultBlockState(), pose, buffers, light, OverlayTexture.NO_OVERLAY);
        pose.popPose();
    }

    @Override public ResourceLocation getTextureLocation(AirToGroundMissile missile) { return InventoryMenu.BLOCK_ATLAS; }
}
