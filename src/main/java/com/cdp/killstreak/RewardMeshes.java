package com.cdp.killstreak;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

record RewardMeshes(BlockRenderDispatcher blocks, PoseStack pose, MultiBufferSource buffers, int light) {
    private static final SupportAircraftRenderer.Section[] DRONE_HULL = {
        new SupportAircraftRenderer.Section(-.218f, .039f, .026f, 0),
        new SupportAircraftRenderer.Section(-.178f, .092f, .05f, .005f),
        new SupportAircraftRenderer.Section(-.086f, .128f, .069f, .01f),
        new SupportAircraftRenderer.Section(.135f, .123f, .067f, .004f),
        new SupportAircraftRenderer.Section(.208f, .087f, .046f, -.006f),
        new SupportAircraftRenderer.Section(.237f, .05f, .03f, -.01f)
    };

    void box(Block block, float x, float y, float z, float w, float h, float d) {
        drawBox(block, x, y, z, w, h, d, light);
    }

    void lit(Block block, float x, float y, float z, float w, float h, float d) {
        drawBox(block, x, y, z, w, h, d, LightTexture.FULL_BRIGHT);
    }

    private void drawBox(Block block, float x, float y, float z, float w, float h, float d, int packedLight) {
        pose.pushPose();
        pose.translate(x, y, z);
        pose.scale(w, h, d);
        blocks.renderSingleBlock(block.defaultBlockState(), pose, buffers, packedLight, OverlayTexture.NO_OVERLAY);
        pose.popPose();
    }

    void quadcopter(float spin, boolean powered) {
        SupportAircraftRenderer.hull(pose, buffers.getBuffer(RenderType.debugQuads()), DRONE_HULL, 0x4B5152, 14, 3, 5);
        box(Blocks.GRAY_CONCRETE, -.074f, .067f, -.12f, .148f, .016f, .22f);
        for (int line = 0; line < 5; line++) {
            box(Blocks.POLISHED_DEEPSLATE, -.067f, .078f, -.102f + line * .020f, .134f, .009f, .008f);
        }
        box(Blocks.GRAY_CONCRETE, -.09f, -.115f, -.12f, .18f, .05f, .25f);
        box(Blocks.BLACK_CONCRETE, -.057f, -.07f, .18f, .114f, .095f, .063f);
        if (powered) lit(Blocks.LIGHT_BLUE_CONCRETE, -.032f, -.05f, .243f, .064f, .055f, .013f);
        for (int x : new int[]{-1, 1}) {
            for (int z : new int[]{-1, 1}) {
                pose.pushPose();
                pose.mulPose(Axis.YP.rotationDegrees(x * (z == 1 ? 47 : 133)));
                box(Blocks.GRAY_CONCRETE, -.032f, -.025f, .09f, .064f, .048f, .34f);
                box(Blocks.POLISHED_DEEPSLATE, -.018f, -.036f, .16f, .036f, .012f, .246f);
                pose.popPose();
                pose.pushPose();
                pose.translate(x * .31f, .027, z * .29f);
                box(Blocks.BLACK_CONCRETE, -.052f, -.045f, -.052f, .104f, .09f, .104f);
                box(Blocks.DEEPSLATE_TILES, -.041f, .030f, -.041f, .082f, .023f, .082f);
                if (powered) lit(z > 0 ? Blocks.LIME_CONCRETE : Blocks.RED_CONCRETE, -.026f, -.05f, -.025f, .052f, .008f, .05f);
                pose.mulPose(Axis.YP.rotationDegrees(x * z * spin + x * 24f));
                box(Blocks.LIGHT_GRAY_CONCRETE, -.15f, .052f, -.018f, .30f, .016f, .036f);
                box(Blocks.GRAY_CONCRETE, -.032f, .051f, -.123f, .064f, .018f, .248f);
                box(Blocks.BLACK_CONCRETE, -.027f, .04f, -.027f, .054f, .037f, .054f);
                pose.popPose();
            }
        }
    }

    void droneGun() {
        box(Blocks.GRAY_CONCRETE, -.073f, -.16f, .039f, .146f, .069f, .205f);
        box(Blocks.BLACK_CONCRETE, -.024f, -.15f, .194f, .048f, .044f, .16f);
        box(Blocks.POLISHED_DEEPSLATE, -.032f, -.157f, .32f, .064f, .059f, .06f);
        lit(Blocks.ORANGE_CONCRETE, -.064f, -.13f, .243f, .033f, .017f, .004f);
    }
}
