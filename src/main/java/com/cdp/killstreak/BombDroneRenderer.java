package com.cdp.killstreak;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.Blocks;

final class BombDroneRenderer extends EntityRenderer<BombDrone> {
    private final BlockRenderDispatcher blocks;

    BombDroneRenderer(EntityRendererProvider.Context context) {
        super(context);
        blocks = context.getBlockRenderDispatcher();
        shadowRadius = 0.24f;
    }

    private static boolean pilotView(BombDrone drone) {
        return DroneCamera.active() && StreakClient.remoteEntityId() == drone.getId();
    }

    @Override public boolean shouldRender(BombDrone drone, Frustum frustum, double x, double y, double z) {
        return drone.rover() && pilotView(drone) || super.shouldRender(drone, frustum, x, y, z);
    }

    @Override public void render(BombDrone drone, float yaw, float partialTick, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        boolean pilotView = pilotView(drone);
        if (pilotView && !drone.rover()) return;
        pose.pushPose();
        if (drone.rover()) {
            float hull = yaw, turret = drone.turretYaw(partialTick);
            var wheels = drone.wheels();
            float pitch = Mth.lerp(partialTick, drone.xRotO, drone.getXRot());
            if (pilotView) {
                var base = DroneCamera.roverRenderBase();
                var correction = base.subtract(drone.getPosition(partialTick));
                pose.translate(correction.x, correction.y, correction.z);
                hull = DroneCamera.roverHullYaw();
                turret = DroneCamera.viewYaw();
                var sight = RoverMotion.gunDirection(drone, base, hull, turret, DroneCamera.viewPitch());
                pitch = (float) Math.toDegrees(Math.atan2(-sight.y, sight.horizontalDistance()));
                wheels = DroneCamera.roverWheels();
            }
            pose.mulPose(Axis.YP.rotationDegrees(-hull));
            EquipmentModel.drawRover(new RewardMeshes(blocks, pose, buffers, light), Mth.wrapDegrees(turret - hull),
                    pitch, drone.recoil(partialTick), wheels, partialTick);
            pose.popPose();
            if (!pilotView) super.render(drone, yaw, partialTick, pose, buffers, light);
            return;
        }
        pose.translate(0, 0.14, 0);
        pose.mulPose(Axis.YP.rotationDegrees(-yaw));
        pose.mulPose(Axis.XP.rotationDegrees(Mth.lerp(partialTick, drone.xRotO, drone.getXRot())));
        var mesh = new RewardMeshes(blocks, pose, buffers, light);
        mesh.quadcopter((drone.tickCount + partialTick) * 105, true);
        if (drone.armed()) {
            float recoil = drone.recoil(partialTick);
            pose.pushPose();
            pose.translate(0, 0, -recoil * .035);
            mesh.droneGun();
            if (recoil > .55f) mesh.lit(Blocks.ORANGE_CONCRETE, -.036f, -.157f, .37f, .072f, .061f, .058f);
            pose.popPose();
        }
        pose.popPose();
        super.render(drone, yaw, partialTick, pose, buffers, light);
    }

    @Override public ResourceLocation getTextureLocation(BombDrone drone) { return InventoryMenu.BLOCK_ATLAS; }
}
