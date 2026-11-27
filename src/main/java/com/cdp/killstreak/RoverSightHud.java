package com.cdp.killstreak;

import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector4f;

@Mod.EventBusSubscriber(modid = KillstreakMod.ID, value = Dist.CLIENT)
public final class RoverSightHud {
    static final int AMBER = 0xFFFFC779;
    private static final int OUTLINE = 0xFF27201A;
    private static Sight projected;

    record Sight(int x, int y, boolean atEdge, float angle) {}

    private RoverSightHud() {}

    @SubscribeEvent
    public static void project(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        projected = null;
        var client = Minecraft.getInstance();
        var level = client.level;
        if (!DroneCamera.active() || !StreakClient.remotePhase().groundControl() || level == null
                || !(level.getEntity(StreakClient.remoteEntityId()) instanceof BombDrone rover)) return;

        float partial = event.getPartialTick(), yaw = rover.turretYaw(partial);
        Vec3 direction = Vec3.directionFromRotation(rover.turretPitch(partial), yaw);
        Vec3 gun = RoverMotion.gunPosition(DroneCamera.roverRenderBase(), DroneCamera.roverHullYaw(), yaw);
        Vec3 camera = event.getCamera().getPosition();
        double distance = RoverMotion.SIGHT_DISTANCE + camera.subtract(gun).dot(direction);
        Vec3 end = gun.add(direction.scale(distance));
        // Trace from the barrel pivot so close cover between it and the muzzle is visible too.
        var hit = level.clip(new ClipContext(gun, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, rover));
        Vec3 relative = hit.getLocation().subtract(camera);
        Matrix4f projection = event.getProjectionMatrix();
        var view = new Matrix4f(projection).mul(event.getPoseStack().last().pose());
        var clip = new Vector4f((float) relative.x, (float) relative.y, (float) relative.z, 1).mul(view);
        var window = client.getWindow();
        projected = screenPosition(clip, projection, window.getGuiScaledWidth(), window.getGuiScaledHeight());
    }

    static Sight screenPosition(Vector4f clip, Matrix4f projection, int width, int height) {
        float cx = width * .5f, cy = height * .5f;
        float dx, dy;
        if (clip.w > .001f) {
            dx = cx * clip.x / clip.w;
            dy = -cy * clip.y / clip.w;
            if (Math.abs(dx) <= cx - 7 && Math.abs(dy) <= cy - 7) {
                return new Sight(Math.round(cx + dx), Math.round(cy + dy), false, 0);
            }
        } else {
            // Keep left/right at the camera plane, then turn the arrow toward the shorter side behind us.
            float rear = Math.max(0, -clip.w) * projection.m00();
            float side = Math.abs(clip.x) < .00001f * rear ? 0 : clip.x;
            dx = cx * (side + Math.copySign(rear, side));
            dy = -cy * clip.y;
        }
        float extentX = Math.max(1, cx - 11), extentY = Math.max(1, cy - 32);
        float scale = Math.max(Math.abs(dx) / extentX, Math.abs(dy) / extentY);
        if (scale < .001f) return null;
        return new Sight(Math.round(cx + dx / scale), Math.round(cy + dy / scale), true,
                (float) Math.toDegrees(Math.atan2(dy, dx)));
    }

    static void draw(GuiGraphics g) {
        if (projected == null) return;
        if (!projected.atEdge) {
            diamond(g, projected.x, projected.y);
            return;
        }
        g.pose().pushPose();
        g.pose().translate(projected.x, projected.y, 0);
        g.pose().mulPose(Axis.ZP.rotationDegrees(projected.angle));
        for (int i = 0; i < 6; i++) {
            g.fill(i - 3, i - 6, i - 2, 7 - i, OUTLINE);
            g.fill(i - 3, i - 5, i - 2, 6 - i, AMBER);
        }
        g.pose().popPose();
    }

    static void diamond(GuiGraphics g, int x, int y) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().mulPose(Axis.ZP.rotationDegrees(45));
        g.renderOutline(-4, -4, 8, 8, OUTLINE);
        g.renderOutline(-3, -3, 6, 6, AMBER);
        g.pose().popPose();
    }
}
