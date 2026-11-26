package com.cdp.killstreak;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.lwjgl.opengl.GL11;

final class GunshipConsole {
    private static final int FRAME = 0x344149, INSET = 0x162127, TRIM = 0x4A5C61, SCREW = 0x879B9A;
    private static final float ARM_WIDTH = 4f / 16;
    private static final float ARM_BONE_LENGTH = 6f / 16;
    private static final int SLEEVE = 0x465852, GLOVE = 0x303E3C;
    private static final int AMBER = 0xFFC278, TEAL = 0x8EEBC7, CYAN = 0x76BABF;
    private static final MultiBufferSource.BufferSource BATCH = MultiBufferSource.immediate(new BufferBuilder(64 * 1024));

    private GunshipConsole() {}

    static void draw(GuiGraphics graphics, int width, int height, float progress) {
        graphics.fill(0, 0, width, height, 0xFF10191E);
        graphics.flush();
        var modelView = RenderSystem.getModelViewStack();
        var previousProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        var sorting = RenderSystem.getVertexSorting();
        modelView.pushPose();
        modelView.setIdentity();
        RenderSystem.applyModelViewMatrix();
        try {
            float tilt = DroneCamera.ease((progress - .23f) / .57f);
            float push = DroneCamera.ease((progress - .76f) / .24f);
            float fov = (57f - 13f * push) * Mth.DEG_TO_RAD;
            RenderSystem.setProjectionMatrix(new Matrix4f().perspective(fov, width / (float) height, .025f, 16), sorting);
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            RenderSystem.enableDepthTest();
            var pose = new PoseStack();
            pose.translate(.045 * (1 - tilt), -.381 - .022 * push, .07 + .55 * push);
            pose.mulPose(Axis.XP.rotationDegrees(24 - 14 * tilt + .28f * Mth.sin(progress * 27)));
            pose.mulPose(Axis.YP.rotationDegrees(-8 * (1 - tilt)));
            pose.mulPose(Axis.ZP.rotationDegrees(.48f * Mth.sin(progress * 21)));
            var v = BATCH.getBuffer(RenderType.debugQuads());
            dashboard(pose.last().pose(), v, progress);
            forearms(pose, v, progress);
            BATCH.endBatch();
        } finally {
            modelView.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(previousProjection, sorting);
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            RenderSystem.disableDepthTest();
        }
        graphics.fillGradient(0, 0, width, height / 4, 0x64091014, 0x00091014);
        graphics.fillGradient(0, height * 3 / 4, width, height, 0x00091014, 0x64091014);
    }

    private static void dashboard(Matrix4f p, VertexConsumer v, float progress) {
        box(p, v, -.98f, -.56f, -2.28f, 1.96f, 1.37f, .27f, 0x243239);
        box(p, v, -.87f, -.29f, -1.75f, 1.74f, .80f, .25f, FRAME);
        box(p, v, -.87f, .49f, -1.76f, 1.74f, .045f, .28f, TRIM);
        box(p, v, -.89f, -.47f, -1.73f, 1.78f, .16f, .95f, FRAME);
        box(p, v, -.89f, -.355f, -.798f, 1.78f, .048f, .047f, TRIM);
        box(p, v, -.865f, -.30f, -1.51f, .077f, .77f, .070f, TRIM);
        box(p, v, .788f, -.30f, -1.51f, .077f, .77f, .070f, TRIM);
        box(p, v, -.49f, -.026f, -1.54f, .91f, .493f, .096f, INSET);
        box(p, v, -.447f, .008f, -1.46f, .824f, .400f, .026f, TRIM);
        box(p, v, -.429f, .022f, -1.433f, .788f, .368f, .006f, 0x102928);

        for (int i = 0; i < 7; i++) {
            float x = -.398f + i * .111f;
            line(p, v, x, .048f, .001f, .312f, 0x254741);
        }
        for (int i = 0; i < 5; i++) line(p, v, -.402f, .064f + i * .066f, .731f, .001f, 0x254741);
        float sweep = .06f + .26f * Mth.positiveModulo(progress * 2.7f, 1f);
        line(p, v, -.418f, sweep, .760f, .007f, progress < .62f ? 0x47716B : 0x70AB96);
        float tx = -.043f, ty = .196f;
        line(p, v, tx - .062f, ty, .044f, .004f, TEAL);
        line(p, v, tx + .020f, ty, .044f, .004f, TEAL);
        line(p, v, tx, ty - .051f, .004f, .033f, TEAL);
        line(p, v, tx, ty + .022f, .004f, .033f, TEAL);
        line(p, v, -.390f, .338f, .081f, .008f, CYAN);
        line(p, v, -.294f, .338f, .033f, .008f, progress > .59f ? TEAL : AMBER);
        for (int i = 0; i < 4; i++) {
            line(p, v, .226f, .080f + i * .053f, .088f - .014f * i, .005f, i == 0 ? TEAL : CYAN);
        }

        box(p, v, -.761f, -.202f, -1.529f, .224f, .579f, .041f, INSET);
        box(p, v, .466f, -.202f, -1.529f, .294f, .579f, .041f, INSET);
        box(p, v, .495f, .14f, -1.500f, .237f, .192f, .023f, 0x233D3C);
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) {
                float x = -.736f + column * .052f, y = .28f - row * .076f;
                box(p, v, x, y, -1.49f, .032f, .032f, .019f, FRAME);
                box(p, v, x + .006f, y + .012f, -1.470f, .020f, .009f, .003f,
                        row == 0 ? AMBER : row == 1 || progress > .66f ? TEAL : 0x516965);
            }
        }
        for (int i = 0; i < 7; i++) {
            box(p, v, .515f + i * .029f, .159f, -1.476f, .012f, .023f + .103f * Math.abs(Mth.sin(i * 1.8f + progress * 17f)),
                    .001f, i >= 5 ? CYAN : TEAL);
        }
        for (int i = 0; i < 5; i++) {
            box(p, v, .505f + i * .045f, .046f, -1.488f, .026f, .023f, .017f,
                    i < progress * 6 ? 0xB6D796 : 0x526160);
        }
        for (int side : new int[]{-1, 1}) {
            for (int i = 0; i < 4; i++) box(p, v, side * .821f - .006f, -.239f + .195f * i, -1.439f,
                    .012f, .012f, .003f, SCREW);
        }

        box(p, v, -.425f, -.265f, -1.483f, .770f, .202f, .045f, INSET);
        for (int row = 0; row < 3; row++) {
            for (int key = 0; key < 12; key++) box(p, v, -.388f + key * .058f, -.236f + row * .053f,
                    -1.438f, .045f, .031f, .009f, row == 2 && key > 8 ? 0x6B807F : FRAME);
        }
        box(p, v, -.379f, -.31f, -1.22f, .479f, .029f, .345f, INSET);
        box(p, v, -.354f, -.282f, -1.205f, .429f, .009f, .309f, 0x788B8C);
        box(p, v, -.333f, -.272f, -1.19f, .392f, .003f, .278f, 0x9CABAA);
        for (int i = 0; i < 8; i++) {
            box(p, v, -.309f, -.269f, -1.169f + i * .027f, .238f + .05f * (i % 2), .001f, .0015f, 0x415B62);
        }
        box(p, v, .276f, -.31f, -1.28f, .228f, .074f, .258f, INSET);
        float raised = .051f * DroneCamera.ease((progress - .47f) / .19f);
        box(p, v, .369f, -.24f - raised, -1.164f, .041f, .115f, .043f, TRIM);
        box(p, v, .333f, -.154f - raised, -1.185f, .113f, .071f, .079f, 0x283237);
        box(p, v, .413f, -.115f - raised, -1.133f, .021f, .021f, .021f, progress > .6f ? TEAL : AMBER);
    }

    private static void forearms(PoseStack pose, VertexConsumer v, float progress) {
        float rest = DroneCamera.ease((progress - .10f) / .34f);
        float reach = DroneCamera.ease((progress - .29f) / .25f);
        float press = DroneCamera.ease((progress - .47f) / .19f);
        for (int side : new int[]{-1, 1}) {
            Vec3 shoulder = new Vec3(side * .36, -.145, -.466);
            Vec3 tip = side < 0
                    ? new Vec3(-.36 + .12 * rest, -.080 - .026 * rest, -1.005 - .097 * rest)
                    : new Vec3(.51 - .116 * reach, -.024 + .079 * reach - .038 * press, -.985 - .158 * reach);
            Vec3 span = tip.subtract(shoulder);
            Vec3 reachDirection = span.normalize();
            Vec3 bend = new Vec3(side * .95, .12, .14);
            Vec3 elbowDirection = bend.subtract(reachDirection.scale(bend.dot(reachDirection))).normalize();
            // The elbow is the intersection of two fixed-length links, bending out toward the seat.
            double offset = Math.sqrt(ARM_BONE_LENGTH * ARM_BONE_LENGTH - span.lengthSqr() * .25);
            Vec3 elbow = shoulder.add(span.scale(.5)).add(elbowDirection.scale(offset));
            armSegment(pose, v, shoulder, elbow, false);
            armSegment(pose, v, elbow, tip, true);
        }
    }

    private static void armSegment(PoseStack pose, VertexConsumer v, Vec3 from, Vec3 to, boolean glove) {
        var axis = to.subtract(from).normalize();
        pose.pushPose();
        pose.translate(from.x, from.y, from.z);
        pose.mulPose(new Quaternionf().rotationTo(0, 0, 1, (float) axis.x, (float) axis.y, (float) axis.z));
        Matrix4f matrix = pose.last().pose();
        float half = ARM_WIDTH * .5f;
        box(matrix, v, -half, -half, 0, ARM_WIDTH, ARM_WIDTH, ARM_BONE_LENGTH, SLEEVE);
        if (glove) drawGlove(matrix, v, half);
        pose.popPose();
    }

    private static void drawGlove(Matrix4f p, VertexConsumer v, float half) {
        // An overlaid cuff changes the color, leaving the shape and dimensions of the forearm intact.
        float edge = half + .0001f;
        float cuff = ARM_BONE_LENGTH - 3f / 16;
        float tip = ARM_BONE_LENGTH + .0001f;
        face(p, v, GLOVE, -half,-half,tip, half,-half,tip, half,half,tip, -half,half,tip);
        face(p, v, shade(GLOVE, 1.24f), -half,edge,tip, half,edge,tip, half,edge,cuff, -half,edge,cuff);
        face(p, v, shade(GLOVE, .86f), -edge,-half,cuff, -edge,-half,tip, -edge,half,tip, -edge,half,cuff);
        face(p, v, shade(GLOVE, .75f), edge,-half,tip, edge,-half,cuff, edge,half,cuff, edge,half,tip);
        face(p, v, shade(GLOVE, .67f), -half,-edge,cuff, half,-edge,cuff, half,-edge,tip, -half,-edge,tip);
    }

    private static void line(Matrix4f p, VertexConsumer v, float x, float y, float w, float h, int color) {
        box(p, v, x, y, -1.425f, w, h, .001f, color);
    }

    private static void box(Matrix4f p, VertexConsumer v, float x, float y, float z, float w, float h, float d, int color) {
        float r = x + w, t = y + h, f = z + d;
        face(p, v, color, x,y,f, r,y,f, r,t,f, x,t,f);
        face(p, v, shade(color, 1.24f), x,t,f, r,t,f, r,t,z, x,t,z);
        face(p, v, shade(color, .86f), x,y,z, x,y,f, x,t,f, x,t,z);
        face(p, v, shade(color, .75f), r,y,f, r,y,z, r,t,z, r,t,f);
        face(p, v, shade(color, .67f), x,y,z, r,y,z, r,y,f, x,y,f);
        face(p, v, shade(color, .81f), r,y,z, x,y,z, x,t,z, r,t,z);
    }

    private static int shade(int color, float value) {
        int red = Math.min(255, Math.round((color >> 16 & 255) * value));
        int green = Math.min(255, Math.round((color >> 8 & 255) * value));
        int blue = Math.min(255, Math.round((color & 255) * value));
        return red << 16 | green << 8 | blue;
    }

    private static void face(Matrix4f p, VertexConsumer v, int color, float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz) {
        corner(p, v, color, ax, ay, az);
        corner(p, v, color, bx, by, bz);
        corner(p, v, color, cx, cy, cz);
        corner(p, v, color, dx, dy, dz);
    }

    private static void corner(Matrix4f p, VertexConsumer v, int color, float x, float y, float z) {
        v.vertex(p, x, y, z).color(color >> 16 & 255, color >> 8 & 255, color & 255, 255).endVertex();
    }
}
