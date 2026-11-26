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

final class UavAircraftRenderer extends EntityRenderer<UavAircraft> {
    private static final SupportAircraftRenderer.Section[] HULL = {
        new SupportAircraftRenderer.Section(-.73f, .038f, .041f, .021f),
        new SupportAircraftRenderer.Section(-.50f, .112f, .088f, .012f),
        new SupportAircraftRenderer.Section(-.16f, .158f, .113f, .013f),
        new SupportAircraftRenderer.Section(.35f, .172f, .137f, -.015f),
        new SupportAircraftRenderer.Section(.56f, .137f, .105f, -.008f),
        new SupportAircraftRenderer.Section(.68f, .067f, .065f, .005f)
    };
    private final BlockRenderDispatcher blocks;

    UavAircraftRenderer(EntityRendererProvider.Context context) {
        super(context);
        blocks = context.getBlockRenderDispatcher();
        shadowRadius = 0.45f;
    }

    @Override public void render(UavAircraft aircraft, float yaw, float partialTick, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        pose.pushPose();
        pose.translate(0, 0.28, 0);
        pose.mulPose(Axis.YP.rotationDegrees(-Mth.rotLerp(partialTick, aircraft.yRotO, aircraft.getYRot())));
        SupportAircraftRenderer.hull(pose, buffers.getBuffer(RenderType.debugQuads()), HULL, 0x777E7F, 14, 3, 5);
        part(pose, buffers, light, Blocks.LIGHT_GRAY_CONCRETE, -1.12f, -0.04f, -0.20f, 2.24f, 0.10f, 0.39f);
        part(pose, buffers, light, Blocks.LIGHT_GRAY_CONCRETE, -0.42f, -0.02f, -0.63f, 0.84f, 0.08f, 0.21f);
        part(pose, buffers, light, Blocks.GRAY_CONCRETE, -0.05f, 0.04f, -0.61f, 0.10f, 0.26f, 0.24f);
        part(pose, buffers, light, Blocks.BLACK_CONCRETE, -0.11f, -0.25f, 0.22f, 0.22f, 0.16f, 0.24f);
        var mesh = new RewardMeshes(blocks, pose, buffers, light);
        mesh.lit(Blocks.CYAN_TERRACOTTA, -.065f, -.219f, .454f, .13f, .085f, .018f);
        pose.pushPose();
        pose.translate(0, .011, -.78);
        pose.mulPose(Axis.ZP.rotationDegrees((aircraft.tickCount + partialTick) * 91));
        mesh.box(Blocks.POLISHED_DEEPSLATE, -.27f, -.018f, -.025f, .54f, .036f, .05f);
        mesh.box(Blocks.POLISHED_DEEPSLATE, -.018f, -.27f, -.025f, .036f, .54f, .05f);
        pose.popPose();
        if (aircraft.isCounter()) {
            part(pose, buffers, light, Blocks.YELLOW_CONCRETE, -0.28f, -0.09f, -0.11f, 0.56f, 0.18f, 0.25f);
            part(pose, buffers, light, Blocks.BLACK_CONCRETE, -0.03f, 0.04f, -0.07f, 0.06f, 0.31f, 0.07f);
            part(pose, buffers, light, Blocks.BLACK_CONCRETE, -0.32f, 0.30f, -0.07f, 0.64f, 0.05f, 0.07f);
        }
        part(pose, buffers, light, Blocks.RED_CONCRETE, -1.14f, -0.03f, -0.16f, 0.12f, 0.10f, 0.20f);
        part(pose, buffers, light, Blocks.LIME_CONCRETE, 1.02f, -0.03f, -0.16f, 0.12f, 0.10f, 0.20f);
        pose.popPose();
        super.render(aircraft, yaw, partialTick, pose, buffers, light);
    }

    private void part(PoseStack pose, MultiBufferSource buffers, int light, Block block,
                      float x, float y, float z, float width, float height, float depth) {
        pose.pushPose();
        pose.translate(x, y, z);
        pose.scale(width, height, depth);
        blocks.renderSingleBlock(block.defaultBlockState(), pose, buffers, light, OverlayTexture.NO_OVERLAY);
        pose.popPose();
    }

    @Override public ResourceLocation getTextureLocation(UavAircraft aircraft) { return InventoryMenu.BLOCK_ATLAS; }
}
