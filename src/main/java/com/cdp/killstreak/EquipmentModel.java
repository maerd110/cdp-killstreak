package com.cdp.killstreak;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.block.Blocks;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.zip.GZIPInputStream;

final class EquipmentModel {
    private static final int STRIDE = 8;
    private static final float[][] GUN_TIPS = {
        {-.873f, -.190f, -1.19f}, {-.982f, -.169f, 1.815f}, {-1.177f, -.176f, 2.434f}
    };
    private static Part[] gunship, tablet, rover;
    private static Part guide;
    private static Part[] carePackage;

    private EquipmentModel() {}

    static void reload(ResourceManager resources) {
        gunship = load(resources, "ac130u", 8);
        tablet = load(resources, "r12_tablet", 2);
        rover = load(resources, "wheelson", 9);
        guide = load(resources, "mortar_guide", 1)[0];
        carePackage = load(resources, "care_package", 3);
    }

    static void drawCarePackage(RewardMeshes mesh, float open) {
        if (carePackage == null) return;
        carePackage[0].draw(mesh);
        var pose = mesh.pose();
        pose.pushPose();
        pose.translate(0, -open * .15f, 0);
        carePackage[2].draw(mesh);
        pose.popPose();
        var lid = carePackage[1];
        pose.pushPose();
        pose.translate(lid.x, lid.y, lid.z);
        pose.mulPose(Axis.XP.rotationDegrees(open * 71));
        pose.translate(-lid.x, -lid.y, -lid.z);
        lid.draw(mesh);
        pose.popPose();
    }

    private static Part[] load(ResourceManager resources, String name, int partCount) {
        var path = KillstreakMod.id("models/entity/" + name + ".mesh.gz");
        try (var raw = resources.open(path);
             var data = new DataInputStream(new BufferedInputStream(new GZIPInputStream(raw)))) {
            if (data.readInt() != 0x4344504D || data.readUnsignedByte() != 1) throw new IOException("Unrecognized mesh format");
            Part[] result = new Part[partCount];
            for (int i = 0; i < result.length; i++) {
                float x = data.readFloat(), y = data.readFloat(), z = data.readFloat();
                int batchCount = data.readUnsignedByte();
                if (batchCount < 1 || batchCount > 2) throw new IOException("Invalid material count");
                Batch[] batches = new Batch[batchCount];
                for (int j = 0; j < batches.length; j++) {
                    int material = data.readUnsignedByte(), count = data.readInt();
                    if (material > 1 || count < 4 || count % 4 != 0 || count > 150_000) throw new IOException("Invalid mesh batch");
                    float[] vertices = new float[count * STRIDE];
                    for (int k = 0; k < vertices.length; k++) vertices[k] = data.readFloat();
                    var texture = KillstreakMod.id("textures/entity/" + name + "_" + material + ".png");
                    batches[j] = new Batch(RenderType.entityCutoutNoCull(texture), vertices);
                }
                result[i] = new Part(x, y, z, batches);
            }
            if (data.read() != -1) throw new IOException("Unexpected mesh data");
            return result;
        } catch (IOException error) {
            throw new IllegalStateException("Could not load " + path, error);
        }
    }

    static void drawGunship(RewardMeshes mesh, SupportAircraft aircraft, float partial, float age) {
        if (gunship == null) return;
        var pose = mesh.pose();
        gunship[0].draw(mesh);
        for (int i = 1; i <= 4; i++) {
            var rotor = gunship[i];
            pose.pushPose();
            pose.translate(rotor.x, rotor.y, rotor.z);
            pose.mulPose(Axis.ZP.rotationDegrees(age * 59 + i * 19));
            pose.translate(-rotor.x, -rotor.y, -rotor.z);
            rotor.draw(mesh);
            pose.popPose();
        }
        for (int i = 0; i < GUN_TIPS.length; i++) {
            float recoil = aircraft.recoil(i, partial);
            float[] tip = GUN_TIPS[i];
            pose.pushPose();
            pose.translate(recoil * (.033 + .018 * i), 0, 0);
            gunship[5 + i].draw(mesh);
            if (recoil > .72f) {
                mesh.lit(Blocks.ORANGE_TERRACOTTA, tip[0] - .10f, tip[1] - .027f, tip[2] - .025f,
                        .11f, .054f, .050f);
            }
            pose.popPose();
        }
    }

    static void drawTablet(RewardMeshes mesh) {
        if (tablet != null) tablet[0].draw(mesh);
    }

    static void drawGuide(RewardMeshes mesh) {
        if (guide != null) guide.draw(mesh);
    }

    static void drawStylus(RewardMeshes mesh) {
        if (tablet != null) tablet[1].draw(mesh);
    }

    static void drawRover(RewardMeshes mesh, float traverse, float pitch, float recoil, RoverMotion.Wheels wheels, float partial) {
        if (rover == null) return;
        rover[0].draw(mesh);
        var pose = mesh.pose();
        for (int index = 3; index < rover.length; index++) {
            var wheel = rover[index];
            pose.pushPose();
            pose.translate(wheel.x, wheel.y, wheel.z);
            pose.mulPose(Axis.XP.rotationDegrees(wheels.angle(wheel.x, partial)));
            pose.translate(-wheel.x, -wheel.y, -wheel.z);
            wheel.draw(mesh);
            pose.popPose();
        }
        pose.pushPose();
        var turret = rover[1];
        pose.translate(turret.x, turret.y, turret.z);
        pose.mulPose(Axis.YP.rotationDegrees(-traverse));
        pose.translate(-turret.x, -turret.y, -turret.z);
        turret.draw(mesh);
        pose.translate(0, RoverMotion.GUN_HEIGHT, 0);
        pose.mulPose(Axis.XP.rotationDegrees(pitch));
        pose.translate(0, -RoverMotion.GUN_HEIGHT, -.965 * recoil * RoverMotion.MODEL_UNIT);
        rover[2].draw(mesh);
        if (recoil > .65f) {
            float unit = (float) RoverMotion.MODEL_UNIT;
            mesh.lit(Blocks.ORANGE_TERRACOTTA, -.82f * unit, (float) RoverMotion.GUN_HEIGHT - .86f * unit,
                    12.71f * unit, 1.64f * unit, 1.71f * unit, 1.82f * unit);
        }
        pose.popPose();
    }

    private record Part(float x, float y, float z, Batch[] batches) {
        void draw(RewardMeshes mesh) {
            var matrix = mesh.pose().last();
            for (Batch batch : batches) batch.draw(matrix, mesh.buffers(), mesh.light());
        }
    }

    private record Batch(RenderType material, float[] vertices) {
        private void draw(PoseStack.Pose matrix, MultiBufferSource buffers, int light) {
            VertexConsumer out = buffers.getBuffer(material);
            for (int i = 0; i < vertices.length; i += STRIDE) {
                out.vertex(matrix.pose(), vertices[i], vertices[i + 1], vertices[i + 2])
                        .color(255, 255, 255, 255).uv(vertices[i + 3], vertices[i + 4])
                        .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light)
                        .normal(matrix.normal(), vertices[i + 5], vertices[i + 6], vertices[i + 7]).endVertex();
            }
        }
    }
}
