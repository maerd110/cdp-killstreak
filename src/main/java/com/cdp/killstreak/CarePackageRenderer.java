package com.cdp.killstreak;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;

final class CarePackageRenderer extends EntityRenderer<CarePackageEntity> {
    private final BlockRenderDispatcher blocks;

    CarePackageRenderer(EntityRendererProvider.Context context) {
        super(context);
        blocks = context.getBlockRenderDispatcher();
        shadowRadius = .45f;
    }

    @Override public boolean shouldRender(CarePackageEntity entity, Frustum frustum, double x, double y, double z) {
        if (entity.carrier()) return frustum.isVisible(entity.getBoundingBox().inflate(6));
        return super.shouldRender(entity, frustum, x, y, z);
    }

    @Override public void render(CarePackageEntity entity, float yaw, float partial, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        var mesh = new RewardMeshes(blocks, pose, buffers, light);
        float age = entity.tickCount + partial;
        float phaseAge = entity.stageAge(partial);
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(180 - yaw));
        if (entity.carrier()) {
            pose.pushPose();
            pose.translate(0, HindRig.HEIGHT_OFFSET, 0);
            pose.mulPose(Axis.XP.rotationDegrees(entity.getViewXRot(partial)));
            pose.mulPose(Axis.ZP.rotationDegrees(entity.roll(partial)));
            HindModel.drawCargo(pose, buffers, light, age);
            pose.popPose();
            if (entity.stage() == CarePackageEntity.Stage.CARRYING) {
                pose.translate(0, -1.95, 0);
                float sway = Mth.sin(age * .22f) * 3.5f + entity.roll(partial) * .23f;
                pose.mulPose(Axis.ZP.rotationDegrees(sway));
                for (float x : new float[]{-.37f, .37f}) {
                    mesh.box(Blocks.GRAY_CONCRETE, x, -.95f, -.08f, .026f, 2.65f, .026f);
                }
                pose.translate(0, -CarePackageService.CARRY_HEIGHT + 1.95, 0);
                EquipmentModel.drawCarePackage(mesh, 0);
            }
        } else if (entity.stage() == CarePackageEntity.Stage.MARKER) {
            pose.translate(0, .095, 0);
            pose.mulPose(Axis.XP.rotationDegrees(90 + entity.getViewXRot(partial)));
            drawMarker(mesh);
        } else {
            boolean landed = entity.stage() == CarePackageEntity.Stage.LANDED;
            if (landed && phaseAge < 13) {
                float damping = (1 - phaseAge / 13);
                pose.translate(0, Math.abs(Mth.sin(phaseAge * .55f)) * .22f * damping * damping, 0);
                pose.mulPose(Axis.ZP.rotationDegrees(Mth.sin(phaseAge * .47f) * 6 * damping));
            }
            pose.mulPose(Axis.XP.rotationDegrees(entity.getViewXRot(partial)));
            pose.mulPose(Axis.ZP.rotationDegrees(entity.roll(partial)));
            float open = entity.stage() == CarePackageEntity.Stage.OPENING
                    ? CarePackageService.smooth(Mth.clamp((phaseAge - 2) / 12, 0, 1)) : 0;
            EquipmentModel.drawCarePackage(mesh, open);
        }
        pose.popPose();
        super.render(entity, yaw, partial, pose, buffers, light);
    }

    static void drawMarker(RewardMeshes mesh) {
        mesh.box(Blocks.POLISHED_DEEPSLATE, -.057f, -.105f, -.057f, .114f, .237f, .114f);
        mesh.box(Blocks.LIGHT_GRAY_CONCRETE, -.058f, -.069f, -.058f, .116f, .025f, .116f);
        mesh.box(Blocks.ORANGE_CONCRETE, -.058f, .063f, -.058f, .116f, .037f, .116f);
        mesh.box(Blocks.IRON_BLOCK, -.035f, .128f, -.035f, .07f, .026f, .07f);
        mesh.box(Blocks.GRAY_CONCRETE, -.014f, .10f, -.09f, .028f, .062f, .04f);
    }

    @Override public ResourceLocation getTextureLocation(CarePackageEntity entity) {
        return KillstreakMod.id("textures/entity/care_package_0.png");
    }
}
