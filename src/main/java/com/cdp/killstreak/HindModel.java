package com.cdp.killstreak;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.zip.GZIPInputStream;

final class HindModel {
    private static final RenderType CAMOUFLAGE = RenderType.entityCutoutNoCull(KillstreakMod.id("textures/entity/hind_camouflage.png"));
    private static final RenderType GLAZING = RenderType.entityCutoutNoCull(KillstreakMod.id("textures/entity/hind_glazing.png"));
    private static Mesh model;
    private static Mesh cargo;
    private static final RenderType CARGO_BODY =
            RenderType.entityCutoutNoCull(KillstreakMod.id("textures/entity/mi24_cargo_body.png"));
    private static final RenderType CARGO_GLASS =
            RenderType.entityCutoutNoCull(KillstreakMod.id("textures/entity/mi24_cargo_glass.png"));

    private HindModel() {}

    static void reload(ResourceManager resources) {
        model = load(resources, "mi24_hind");
        cargo = load(resources, "mi24_cargo");
    }

    private static Mesh load(ResourceManager resources, String name) {
        var path = KillstreakMod.id("models/entity/" + name + ".mesh.gz");
        try (var raw = resources.open(path);
             var data = new DataInputStream(new BufferedInputStream(new GZIPInputStream(raw)))) {
            if (data.readInt() != 0x48494E44 || data.readUnsignedByte() != 1) throw new IOException("Unrecognized Hind mesh");
            return new Mesh(Part.read(data), Part.read(data), Part.read(data), Part.read(data));
        } catch (IOException error) {
            throw new IllegalStateException("Could not load " + path, error);
        }
    }

    static void draw(PoseStack pose, MultiBufferSource buffers, int light, float age) {
        draw(model, CAMOUFLAGE, GLAZING, pose, buffers, light, age);
    }

    static void drawCargo(PoseStack pose, MultiBufferSource buffers, int light, float age) {
        draw(cargo, CARGO_BODY, CARGO_GLASS, pose, buffers, light, age);
    }

    private static void draw(Mesh mesh, RenderType body, RenderType glass, PoseStack pose,
                             MultiBufferSource buffers, int light, float age) {
        if (mesh == null) return;
        mesh.body.draw(pose, buffers, body, light);
        mesh.glass.draw(pose, buffers, glass, light);
        mesh.mainRotor.rotate(pose, buffers, body, light, Axis.YP, age * 39);
        mesh.tailRotor.rotate(pose, buffers, body, light, Axis.XP, age * 89.7f);
    }

    private record Mesh(Part body, Part glass, Part mainRotor, Part tailRotor) {}

    private record Part(float x, float y, float z, float[] vertices) {
        private static final int STRIDE = 8;

        static Part read(DataInputStream data) throws IOException {
            float x = data.readFloat(), y = data.readFloat(), z = data.readFloat();
            int count = data.readInt();
            if (count < 4 || count % 4 != 0 || count > 100_000) throw new IOException("Invalid Hind vertex count: " + count);
            float[] vertices = new float[count * STRIDE];
            for (int i = 0; i < vertices.length; i++) vertices[i] = data.readFloat();
            return new Part(x, y, z, vertices);
        }

        void draw(PoseStack pose, MultiBufferSource buffers, RenderType material, int light) {
            var out = buffers.getBuffer(material);
            var matrix = pose.last();
            for (int i = 0; i < vertices.length; i += STRIDE) {
                out.vertex(matrix.pose(), vertices[i], vertices[i + 1], vertices[i + 2])
                        .color(255, 255, 255, 255).uv(vertices[i + 3], vertices[i + 4])
                        .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light)
                        .normal(matrix.normal(), vertices[i + 5], vertices[i + 6], vertices[i + 7]).endVertex();
            }
        }

        void rotate(PoseStack pose, MultiBufferSource buffers, RenderType material, int light, Axis axis, float angle) {
            pose.pushPose();
            pose.translate(x, y, z);
            pose.mulPose(axis.rotationDegrees(angle));
            pose.translate(-x, -y, -z);
            draw(pose, buffers, material, light);
            pose.popPose();
        }
    }
}
