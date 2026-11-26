package com.cdp.killstreak;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;

import java.util.EnumSet;

final class TabletCallIn {
    static final float TAP_CONTACT = .685f;
    static final float STYLUS_LENGTH = .50f;
    private static final RenderType SCREEN = screen("screen_pattern");
    private static final RenderType GUNSHIP_TOP = screen("gunship_top");
    private static final RenderType MISSILE_TOP = screen("air_to_ground_missile_top");
    private static final RenderType ROVER_TOP = screen("rover_top");

    private static final ModelPart.Cube THUMB = gripPart(-.420f, -.023f, .025f, .041f, .067f, .043f);
    private static final ModelPart.Cube THUMB_BASE = gripPart(-.443f, -.043f, -.046f, .032f, .070f, .094f);
    private static final ModelPart.Cube INDEX = gripPart(-.419f, .003f, -.075f, .094f, .032f, .043f);

    private TabletCallIn() {}

    static void supportGrip(Minecraft client, RewardMeshes mesh) {
        var skin = mesh.buffers().getBuffer(RenderType.entityCutoutNoCull(client.player.getSkinTextureLocation()));
        var transform = mesh.pose().last();
        for (var part : new ModelPart.Cube[]{THUMB, THUMB_BASE, INDEX}) {
            part.compile(transform, skin, mesh.light(), OverlayTexture.NO_OVERLAY, 1, 1, 1, 1);
        }
    }

    private static ModelPart.Cube gripPart(float x, float y, float z, float w, float h, float d) {
        // Use the tip of the left arm on the player skin for the fingers around the bezel.
        return new ModelPart.Cube(35, 59, x * 16, y * 16, z * 16, w * 16, h * 16, d * 16,
                0, 0, 0, false, 64, 64, EnumSet.allOf(Direction.class));
    }

    static void draw(Minecraft client, RewardMeshes mesh, float progress, ResourceLocation reward) {
        draw(client, mesh, progress, reward, false);
    }

    static void draw(Minecraft client, RewardMeshes mesh, float progress, ResourceLocation reward, boolean closing) {
        EquipmentModel.drawTablet(mesh);
        boolean gunship = reward.equals(StreakRewards.GUNSHIP.id());
        boolean rover = reward.equals(StreakRewards.ROVER.id());
        boolean confirmed = progress >= TAP_CONTACT;
        panel(mesh, SCREEN, -.344f, -.184f, .316f, .185f, .059f, 255, 255, 255);
        panel(mesh, gunship ? GUNSHIP_TOP : rover ? ROVER_TOP : MISSILE_TOP,
                .151f, -.042f, .299f, .098f, .062f, 104, 204, 175);

        var muted = Blocks.CYAN_TERRACOTTA;
        var signal = confirmed ? Blocks.LIME_TERRACOTTA : Blocks.LIGHT_BLUE_TERRACOTTA;
        ink(mesh, -.315f, .146f, .610f, .002f, muted);
        ink(mesh, -.172f, .029f, .305f, .002f, muted);
        ink(mesh, -.172f, -.082f, .305f, .002f, muted);
        ink(mesh, -.174f, -.081f, .002f, .111f, muted);
        ink(mesh, .132f, -.081f, .002f, .111f, muted);
        for (int i = 0; i < 11; i++) {
            float x = -.152f + i * .027f;
            ink(mesh, x, -.079f, .0015f, i % 5 == 0 ? .015f : .006f, muted);
            ink(mesh, x, .023f, .0015f, .006f, muted);
        }
        float sweep = -.162f + .278f * Mth.clamp(progress, 0, 1);
        ink(mesh, sweep, -.069f, .003f, .087f, signal);
        ink(mesh, -.098f, -.028f, .068f, .003f, signal);
        ink(mesh, .005f, -.028f, .068f, .003f, signal);
        ink(mesh, -.015f, -.048f, .003f, .046f, signal);
        for (int i = 0; i < 5; i++) {
            ink(mesh, -.308f, -.106f + i * .036f, .020f + .017f * ((i * 3 + 2) % 5), .003f, muted);
            ink(mesh, .154f + i * .025f, -.076f, .019f, .008f,
                    i < 1 + progress * 5 ? signal : Blocks.GRAY_TERRACOTTA);
        }
        ink(mesh, -.299f, .064f, .076f, .003f, signal);
        ink(mesh, -.264f, .038f, .003f, .056f, signal);
        ink(mesh, -.115f, -.161f, .239f, .056f, confirmed ? Blocks.GREEN_CONCRETE : Blocks.LIME_TERRACOTTA);
        ink(mesh, -.115f, -.161f, .239f, .003f, signal);

        String telemetry = gunship ? "tablet.gunship_status" : rover ? "tablet.rover_status" : "tablet.missile_status";
        text(client, mesh, "hud.cdp_killstreak." + telemetry, -.311f, .125f, .00175f, .067f);
        centered(client, mesh, "reward.cdp_killstreak." + reward.getPath(), -.022f, .115f, .0039f, .300f);
        centered(client, mesh, "hud.cdp_killstreak.tablet." + (closing ? "disconnect" : "start"),
                .0045f, -.117f, .0035f, .218f);
    }

    private static void centered(Minecraft client, RewardMeshes mesh, String key, float x, float y, float size, float width) {
        int pixels = Math.max(1, client.font.width(Component.translatable(key)));
        float fitted = Math.min(size, width / pixels);
        text(client, mesh, key, x - pixels * fitted * .5f, y, fitted, .067f);
    }

    private static void ink(RewardMeshes mesh, float x, float y, float w, float h, net.minecraft.world.level.block.Block block) {
        mesh.lit(block, x, y, .064f, w, h, .001f);
    }

    private static RenderType screen(String name) {
        return RenderType.entityCutoutNoCull(KillstreakMod.id("textures/gui/tablet/" + name + ".png"));
    }

    private static void panel(RewardMeshes mesh, RenderType layer, float left, float bottom, float right, float top,
                              float depth, int r, int g, int b) {
        var out = mesh.buffers().getBuffer(layer);
        var pose = mesh.pose().last();
        pixel(out, pose, left, bottom, depth, 0, 1, r, g, b);
        pixel(out, pose, right, bottom, depth, 1, 1, r, g, b);
        pixel(out, pose, right, top, depth, 1, 0, r, g, b);
        pixel(out, pose, left, top, depth, 0, 0, r, g, b);
    }

    private static void pixel(VertexConsumer out, com.mojang.blaze3d.vertex.PoseStack.Pose pose,
                              float x, float y, float z, float u, float v, int r, int g, int b) {
        out.vertex(pose.pose(), x, y, z).color(r, g, b, 255).uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT)
                .normal(pose.normal(), 0, 0, 1).endVertex();
    }

    static void stylus(RewardMeshes mesh, float x, float y, float z, float pitch, float roll) {
        var pose = mesh.pose();
        pose.pushPose();
        pose.translate(x, y, z);
        pose.mulPose(Axis.ZP.rotationDegrees(roll));
        pose.mulPose(Axis.XP.rotationDegrees(pitch));
        pose.scale(1.16f, STYLUS_LENGTH / .1978f, 1.16f);
        // Keep the imported pen's tip at the animated point of contact.
        pose.translate(-.00096f, .09208f, .00027f);
        EquipmentModel.drawStylus(mesh);
        pose.popPose();
    }

    static void text(Minecraft client, RewardMeshes mesh, String key, float x, float y, float size, float surface) {
        var pose = mesh.pose();
        pose.pushPose();
        pose.translate(x, y, surface);
        pose.scale(size, -size, size);
        client.font.drawInBatch(Component.translatable(key), 0, 0, 0xFFE4F4EA, false,
                pose.last().pose(), mesh.buffers(), Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
        pose.popPose();
    }
}
