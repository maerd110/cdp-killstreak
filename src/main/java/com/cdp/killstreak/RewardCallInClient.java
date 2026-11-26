package com.cdp.killstreak;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = KillstreakMod.ID, value = Dist.CLIENT)
public final class RewardCallInClient {
    private static RewardPresentation animation;
    private static ResourceLocation reward;
    private static long started;
    private static int duration;
    private static boolean playedClick;
    private static boolean aiming;
    private static float startAimBlend;
    private static long aimChanged;
    private static CameraType guidePreviousCamera;
    private static CameraType tabletPreviousCamera;
    private static ResourceLocation pendingTablet, linkedTablet;
    private static long pendingTabletUntil;
    private static int linkedEntity = -1;
    private static boolean closingTablet;
    private static final int TABLET_CLOSE_MILLIS = 1120;

    private RewardCallInClient() {}

    static boolean active() { return animation != null; }
    static boolean guiding() { return animation == RewardPresentation.GUIDE; }
    static boolean aiming() { return guiding() && aiming; }
    static boolean setAiming(boolean next) {
        if (aiming == next) return false;
        startAimBlend = aimBlend();
        aiming = next;
        aimChanged = Util.getMillis();
        if (aiming) {
            var options = Minecraft.getInstance().options;
            guidePreviousCamera = options.getCameraType();
            options.setCameraType(CameraType.FIRST_PERSON);
        } else {
            restoreGuideCamera();
        }
        return true;
    }

    static float aimBlend() {
        if (!guiding()) return 0;
        return Mth.lerp(smooth((Util.getMillis() - aimChanged) / 185f), startAimBlend, aiming ? 1f : 0f);
    }
    static boolean locksMovement() { return animation != null && animation.locksMovement && !closingTablet; }

    private static boolean tablet() {
        return animation == RewardPresentation.TABLET || animation == RewardPresentation.GUNSHIP;
    }

    static void remoteChanged(RemotePhase phase, int entity, boolean returningFromCamera) {
        var client = Minecraft.getInstance();
        if (linkedTablet != null && linkedEntity != entity) {
            var ended = linkedTablet;
            linkedTablet = null;
            linkedEntity = -1;
            if (entity < 0 && returningFromCamera && client.player != null && client.player.isAlive() && !client.player.isSpectator()) {
                receive(ended, TABLET_CLOSE_MILLIS / 50);
                duration = TABLET_CLOSE_MILLIS;
                closingTablet = true;
                tabletPreviousCamera = client.options.getCameraType();
                client.options.setCameraType(CameraType.FIRST_PERSON);
            }
        }
        if (entity >= 0 && pendingTablet != null && Util.getMillis() <= pendingTabletUntil
                && (phase == RemotePhase.GUNSHIP && pendingTablet.equals(StreakRewards.GUNSHIP.id())
                || phase == RemotePhase.ROVER && pendingTablet.equals(StreakRewards.ROVER.id())
                || phase.missile() && pendingTablet.equals(StreakRewards.MISSILE.id()))) {
            linkedTablet = pendingTablet;
            linkedEntity = entity;
            pendingTablet = null;
            animation = null;
        }
    }

    static void tick(Minecraft client) {
        long now = Util.getMillis();
        if (pendingTablet != null && (now > pendingTabletUntil || client.player == null || !client.player.isAlive())) {
            receive(null, 0);
        }
        if (closingTablet && (client.player == null || !client.player.isAlive() || now - started >= duration)) {
            receive(null, 0);
        }
    }

    static void receive(ResourceLocation id, int ticks) {
        restoreGuideCamera();
        if (tabletPreviousCamera != null) {
            var options = Minecraft.getInstance().options;
            if (options.getCameraType() == CameraType.FIRST_PERSON) options.setCameraType(tabletPreviousCamera);
            tabletPreviousCamera = null;
        }
        if (id == null) {
            pendingTablet = linkedTablet = null;
            linkedEntity = -1;
        } else if (ticks == 0 && tablet() && !closingTablet && id.equals(reward)) {
            // A successful deployment sends the zero-duration packet just before the remote view.
            pendingTablet = id;
            pendingTabletUntil = Util.getMillis() + 300;
            return;
        } else if (ticks > 0) {
            pendingTablet = null;
        }
        closingTablet = false;
        animation = ticks == 0 ? null : StreakRewards.byId(id.toString()).map(StreakRewards.Reward::presentation).orElse(null);
        reward = id;
        started = Util.getMillis();
        duration = ticks * 50;
        playedClick = false;
        aiming = false;
        startAimBlend = 0;
        aimChanged = started;
        ClientRewardInput.syncLocks();
    }

    static void announce(ResourceLocation id, boolean ally, String user) {
        String suffix = id.getPath() + (ally ? ".ally" : ".enemy");
        var client = Minecraft.getInstance();
        var sound = SoundEvent.createVariableRangeEvent(KillstreakMod.id("radio." + suffix));
        if (id.equals(StreakRewards.ATTACK_DRONE.id()) || id.equals(StreakRewards.MORTAR.id())
                || id.equals(StreakRewards.HELICOPTER.id()) || id.equals(StreakRewards.GUNSHIP.id()) || id.equals(StreakRewards.ROVER.id())) {
            sound = SoundEvents.NOTE_BLOCK_PLING.value();
        }
        client.getSoundManager().play(SimpleSoundInstance.forUI(sound, 1f, .9f));
        RewardNotices.receive(id, user, ally);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void render(RenderHandEvent event) {
        var client = Minecraft.getInstance();
        if (!active() || client.player == null || StreakClient.hasRemoteView()) return;
        event.setCanceled(true);
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        float scope = aimBlend();
        if (scope > .83f) return;
        float progress = Mth.clamp((Util.getMillis() - started) / (float) (guiding() ? 680 : duration), 0, 1);
        boolean tablet = tablet();
        float tabletMotion = closingTablet ? Mth.lerp(progress, .52f, 1f) : progress * .72f;
        if ((tablet ? tabletMotion >= TabletCallIn.TAP_CONTACT : progress >= .50f) && !playedClick) {
            playedClick = true;
            client.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), .8f, .35f));
        }
        var pose = event.getPoseStack();
        var mesh = new RewardMeshes(client.getBlockRenderer(), pose, event.getMultiBufferSource(), event.getPackedLight());
        float lift = smooth(progress / .30f) * (guiding() ? 1 : 1 - smooth((progress - .75f) / .25f));
        float press = smooth((progress - .35f) / .15f) * (1 - smooth((progress - .54f) / .15f));
        pose.pushPose();
        if (guiding()) {
            pose.translate(.037 * (1 - scope), -.79 + lift * .415 + scope * .335, -.78 + scope * .26);
        } else {
            if (tablet) lift = closingTablet ? 1 - smooth((tabletMotion - .79f) / .21f) : smooth(tabletMotion / .30f);
            pose.translate(0, -.76 + lift * .53, -.94);
        }
        if (animation == RewardPresentation.RADIO) {
            float swing = 1 - lift;
            float putAway = smooth((progress - .73f) / .27f);
            pose.translate(-.275 - swing * .16, .028 - swing * .093, .045 + swing * .215);
            pose.mulPose(Axis.YP.rotationDegrees(13 + swing * 31 - putAway * 19));
            pose.mulPose(Axis.XP.rotationDegrees(-6 - swing * 37));
            pose.mulPose(Axis.ZP.rotationDegrees(10 + swing * 32 - press * 4));
            arm(client, mesh, HumanoidArm.LEFT, -.096f + press * .018f, -.101f, .037f, -59, -21);
            radio(client, mesh, press);
        } else if (tablet) {
            drawTablet(client, mesh, lift, tabletMotion, closingTablet);
        } else if (guiding()) {
            pose.mulPose(Axis.XP.rotationDegrees(11 * (1 - scope)));
            pose.mulPose(Axis.YP.rotationDegrees(-4 * (1 - scope)));
            pose.mulPose(Axis.ZP.rotationDegrees(6 * (1 - scope)));
            arm(client, mesh, HumanoidArm.LEFT, -.139f, -.061f, .017f, -58, -48);
            arm(client, mesh, HumanoidArm.RIGHT, .162f, -.060f, .015f, -61, 46);
            drawGuide(mesh);
        } else {
            float release = smooth((progress - .63f) / .32f);
            arm(client, mesh, HumanoidArm.LEFT, -.18f - release * .13f, -.115f - release * .16f, -.115f, -55, -27);
            arm(client, mesh, HumanoidArm.RIGHT, .188f - press * .022f + release * .13f,
                    -.105f + press * .055f - release * .16f, -.115f, -58, 27);
            pose.translate(0, release * .75, -.2 - release * 1.2);
            pose.scale(.66f, .66f, .66f);
            pose.mulPose(Axis.XP.rotationDegrees(21 - release * 33));
            mesh.quadcopter(Math.max(0, progress - .48f) * 1080, progress >= .48f);
            if (reward.equals(StreakRewards.ATTACK_DRONE.id())) mesh.droneGun();
        }
        pose.popPose();
    }

    private static void drawTablet(Minecraft client, RewardMeshes mesh, float lift, float progress, boolean closing) {
        float breath = Mth.sin(progress * 10.8f - .2f) * lift;
        float drift = Mth.sin(progress * 7.4f + .85f) * lift;
        float settle = smooth((progress - .24f) / .05f) * (1 - smooth((progress - .30f) / .15f));
        float undock = smooth((progress - .40f) / .12f);
        float sweep = smooth((progress - .50f) / .14f);
        float gripLoad = undock - sweep;
        float strike = smooth((progress - .645f) / (TabletCallIn.TAP_CONTACT - .645f));
        float liftTip = smooth((progress - .695f) / .063f);
        float tap = strike * (1 - liftTip);
        float impact = smooth((progress - .674f) / .023f) * (1 - smooth((progress - .697f) / .055f));
        float rebound = smooth((progress - .718f) / .045f) * (1 - smooth((progress - .763f) / .08f));
        float load = impact - .46f * rebound;

        var pose = mesh.pose();
        pose.translate(.009f * drift - .010f * gripLoad, .037f * lift + .007f * breath + .014f * settle - .017f * load,
                .105f * lift + .010f * breath - .018f * load);
        pose.mulPose(Axis.ZP.rotationDegrees((1 - lift) * -12 + 1.05f * drift + 1.65f * gripLoad - 1.25f * load));
        pose.mulPose(Axis.YP.rotationDegrees(1.15f * breath - 1.8f * gripLoad));
        pose.mulPose(Axis.XP.rotationDegrees(.82f * drift - 2.65f * load - 1.4f * settle));
        arm(client, mesh, HumanoidArm.LEFT, -.438f, -.065f - .005f * load, -.085f, -68 - 2.6f * load, -22 + 1.7f * breath);
        TabletCallIn.supportGrip(client, mesh);

        float reach = smooth((progress - .19f) / .20f);
        float windup = smooth((progress - .57f) / .06f) * (1 - strike);
        float returnPen = smooth((progress - .76f) / .17f);
        float px = Mth.lerp(returnPen, .404f + .090f * undock - .395f * sweep, .404f);
        float py = Mth.lerp(returnPen, -.250f + .018f * undock + .100f * sweep + .022f * windup, -.250f);
        float pz = Mth.lerp(returnPen, .078f + .084f * undock - .096f * tap + .021f * windup, .078f);
        float penPitch = 12f * sweep * (1 - returnPen);
        float penRoll = -74f * sweep * (1 - returnPen);
        float grip = TabletCallIn.STYLUS_LENGTH * .59f;
        float gripXY = grip * Mth.cos(penPitch * Mth.DEG_TO_RAD);
        float gripX = px - gripXY * Mth.sin(penRoll * Mth.DEG_TO_RAD);
        float gripY = py + gripXY * Mth.cos(penRoll * Mth.DEG_TO_RAD);
        float gripZ = pz + grip * Mth.sin(penPitch * Mth.DEG_TO_RAD);
        float wristSway = (1 - .85f * tap) * Mth.sin(progress * 17.4f + .32f) * lift;
        arm(client, mesh, HumanoidArm.RIGHT, Mth.lerp(reach, .59f, gripX + .025f) + .008f * wristSway,
                Mth.lerp(reach, -.37f, gripY - .026f) + .006f * wristSway,
                Mth.lerp(reach, .16f, gripZ + .025f), -55 + 5f * windup - 7f * tap + 2f * wristSway,
                22 - 9 * sweep + 2f * wristSway);
        TabletCallIn.draw(client, mesh, progress, reward, closing);
        TabletCallIn.stylus(mesh, px, py, pz, penPitch, penRoll);
    }

    static void drawGuideHud(GuiGraphics gui, int width, int height) {
        long remaining = Math.max(0, duration - (Util.getMillis() - started));
        GuideOptics.draw(gui, width, height, aimBlend(), (remaining + 999) / 1000);
    }

    static void drawTabletReturnFade(GuiGraphics gui, int width, int height) {
        if (!closingTablet) return;
        int alpha = Math.round(255 * (1 - smooth((Util.getMillis() - started - 45) / 145f)));
        if (alpha > 0) gui.fill(0, 0, width, height, alpha << 24 | 0x0C151D);
    }

    @SubscribeEvent
    public static void zoomGuide(ViewportEvent.ComputeFov event) {
        if (guiding() && Minecraft.getInstance().options.getCameraType().isFirstPerson()) {
            event.setFOV(event.getFOV() * (1 - .46 * aimBlend()));
        }
    }

    @SubscribeEvent
    public static void hideCrosshair(RenderGuiOverlayEvent.Pre event) {
        if (aimBlend() > .08f && event.getOverlay().id().equals(VanillaGuiOverlay.CROSSHAIR.id())) event.setCanceled(true);
    }

    private static void restoreGuideCamera() {
        if (guidePreviousCamera == null) return;
        var options = Minecraft.getInstance().options;
        if (options.getCameraType() == CameraType.FIRST_PERSON) options.setCameraType(guidePreviousCamera);
        guidePreviousCamera = null;
    }

    static void drawGuide(RewardMeshes mesh) {
        mesh.box(Blocks.POLISHED_DEEPSLATE, -.139f, -.065f, -.158f, .258f, .181f, .30f);
        mesh.box(Blocks.GRAY_TERRACOTTA, -.120f, .116f, -.158f, .219f, .031f, .253f);
        mesh.box(Blocks.BLACK_CONCRETE, -.125f, -.087f, -.139f, .219f, .032f, .252f);
        mesh.box(Blocks.POLISHED_DEEPSLATE, .10f, -.12f, -.076f, .081f, .197f, .143f);
        mesh.box(Blocks.BLACK_CONCRETE, .162f, -.120f, -.065f, .028f, .164f, .12f);
        for (int ridge = 0; ridge < 6; ridge++) {
            mesh.box(Blocks.GRAY_CONCRETE, .187f, -.108f + ridge * .021f, -.055f, .007f, .010f, .099f);
        }
        for (int side : new int[]{-1, 1}) {
            float x = side * .073f - .02f;
            mesh.box(Blocks.BLACK_CONCRETE, x - .054f, -.046f, -.198f, .108f, .132f, .074f);
            mesh.box(Blocks.GRAY_CONCRETE, x - .047f, -.035f, -.211f, .094f, .104f, .015f);
            mesh.box(Blocks.BLACK_CONCRETE, x - .057f, -.051f, .123f, .114f, .139f, .047f);
            if (side == -1) {
                mesh.box(Blocks.GRAY_CONCRETE, x - .045f, -.040f, .169f, .090f, .113f, .011f);
                mesh.box(Blocks.BLACK_CONCRETE, x - .035f, -.027f, .179f, .070f, .087f, .004f);
            }
            for (int i = 0; i < 4; i++) {
                mesh.box(Blocks.POLISHED_DEEPSLATE, x - .041f + i * .021f, .143f, -.101f, .011f, .008f, .056f);
            }
        }
        mesh.box(Blocks.BLACK_CONCRETE, -.042f, .126f, .052f, .076f, .023f, .056f);
        mesh.lit(Blocks.LIME_TERRACOTTA, -.029f, .136f, .108f, .048f, .008f, .004f);
        mesh.box(Blocks.GRAY_CONCRETE, -.141f, -.047f, -.093f, .014f, .096f, .15f);
        drawEyecup(mesh);
    }

    private static void drawEyecup(RewardMeshes mesh) {
        var matrix = mesh.pose().last().pose();
        var out = mesh.buffers().getBuffer(RenderType.debugQuads());
        for (int i = 0; i < 16; i++) {
            float angle = i * Mth.TWO_PI / 16, next = (i + 1) * Mth.TWO_PI / 16;
            opticsVertex(out, matrix, angle, .052f, .157f, 0x182128);
            opticsVertex(out, matrix, next, .052f, .157f, 0x182128);
            opticsVertex(out, matrix, next, .078f, .223f, 0x242F39);
            opticsVertex(out, matrix, angle, .078f, .223f, 0x242F39);
            opticsVertex(out, matrix, angle, .078f, .223f, 0x37444F);
            opticsVertex(out, matrix, next, .078f, .223f, 0x37444F);
            opticsVertex(out, matrix, next, .066f, .224f, 0x121C26);
            opticsVertex(out, matrix, angle, .066f, .224f, 0x121C26);
            opticsVertex(out, matrix, angle, .066f, .224f, 0x15212C);
            opticsVertex(out, matrix, next, .066f, .224f, 0x15212C);
            opticsVertex(out, matrix, next, 0, .173f, 0x060B12);
            opticsVertex(out, matrix, angle, 0, .173f, 0x060B12);
        }
    }

    private static void opticsVertex(com.mojang.blaze3d.vertex.VertexConsumer out, org.joml.Matrix4f matrix,
                                     float angle, float radius, float depth, int color) {
        out.vertex(matrix, .053f + Mth.cos(angle) * radius, .048f + Mth.sin(angle) * radius * 1.09f, depth)
                .color(color >> 16 & 255, color >> 8 & 255, color & 255, 255).endVertex();
    }

    private static float smooth(float value) {
        float t = Mth.clamp(value, 0, 1);
        return t * t * (3 - 2 * t);
    }

    private static void arm(Minecraft client, RewardMeshes mesh, HumanoidArm arm, float x, float y, float z,
                            float pitch, float roll) {
        if (!(client.getEntityRenderDispatcher().getRenderer(client.player) instanceof PlayerRenderer renderer)) return;
        var pose = mesh.pose();
        pose.pushPose();
        pose.translate(x, y, z);
        pose.mulPose(Axis.ZP.rotationDegrees(roll));
        pose.mulPose(Axis.XP.rotationDegrees(pitch));
        pose.scale(.85f, .85f, .85f);
        // Place the hand at the requested grip by offsetting the vanilla model's shoulder and palm.
        pose.translate((arm == HumanoidArm.LEFT ? -5.75f : 5.75f) / 16f, -10.5f / 16f, 0);
        if (arm == HumanoidArm.LEFT) renderer.renderLeftHand(pose, mesh.buffers(), mesh.light(), client.player);
        else renderer.renderRightHand(pose, mesh.buffers(), mesh.light(), client.player);
        pose.popPose();
    }

    static void radio(Minecraft client, RewardMeshes mesh, float press) {
        mesh.box(Blocks.GRAY_TERRACOTTA, -.114f, -.165f, -.044f, .228f, .344f, .072f);
        mesh.box(Blocks.POLISHED_DEEPSLATE, -.121f, -.150f, -.035f, .242f, .310f, .084f);
        mesh.box(Blocks.BLACK_CONCRETE, -.092f, -.128f, .043f, .184f, .269f, .011f);
        mesh.lit(Blocks.BLACK_TERRACOTTA, -.085f, -.108f, .054f, .170f, .227f, .004f);
        mesh.box(Blocks.GRAY_CONCRETE, -.076f, .141f, .032f, .152f, .027f, .019f);
        mesh.box(Blocks.BLACK_CONCRETE, -.041f, .152f, .051f, .082f, .006f, .004f);
        for (int side : new int[]{-1, 1}) {
            float x = side * .118f;
            for (int i = 0; i < 6; i++) {
                mesh.box(Blocks.GRAY_CONCRETE, x - .015f, -.123f + i * .037f, .028f, .026f, .010f, .024f);
            }
            mesh.box(Blocks.BLACK_CONCRETE, x - .018f, -.158f, .018f, .035f, .030f, .034f);
            mesh.box(Blocks.BLACK_CONCRETE, x - .018f, .132f, .018f, .035f, .032f, .034f);
        }
        var accent = reward != null && reward.equals(StreakRewards.COUNTER_UAV.id()) ? Blocks.ORANGE_TERRACOTTA : Blocks.CYAN_TERRACOTTA;
        mesh.lit(accent, -.080f, .093f, .058f, .160f, .012f, .002f);
        mesh.lit(accent, -.076f, -.098f, .058f, .152f, .036f, .002f);
        mesh.lit(press > .45f ? Blocks.LIME_CONCRETE : Blocks.GRAY_CONCRETE, .049f, .099f, .060f, .021f, .006f, .001f);
        mesh.box(Blocks.BLACK_CONCRETE, .102f - press * .008f, .033f, -.004f, .026f, .052f, .037f);
        TabletCallIn.text(client, mesh, "hud.cdp_killstreak.device." + (reward == null ? "uav" : reward.getPath()),
                -.070f, .051f, .0026f, .061f);
        TabletCallIn.text(client, mesh, "hud.cdp_killstreak.device." + (press > .45f ? "sent" : "standby"),
                -.061f, -.071f, .0024f, .061f);
    }
}
