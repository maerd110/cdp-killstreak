package com.cdp.killstreak;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.Item;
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
    private static int guideRequest, lastGuideRequest;
    private static int guideSlot;
    private static Item guideHeldItem;
    private static CameraType tabletPreviousCamera;
    private static ResourceLocation pendingTablet, linkedTablet;
    private static long pendingTabletUntil;
    private static int linkedEntity = -1;
    private static boolean closingTablet;
    private static final int TABLET_CLOSE_MILLIS = 1120;
    private static final float GUIDE_OPTICS_HANDOFF = .83f;
    private static final int MARKER_RELEASE_MILLIS = 250;
    private static final int MARKER_THROW_MILLIS = 525;
    private static final int MARKER_STOW_MILLIS = 230;
    private static long markerThrowStart;
    private static long markerStowStart;
    private static boolean markerReleased;

    private RewardCallInClient() {}

    static boolean active() { return animation != null; }
    static boolean guiding() { return animation == RewardPresentation.GUIDE; }
    static boolean marker() { return animation == RewardPresentation.MARKER; }
    static boolean markerThrown() { return markerThrowStart != 0; }
    static boolean markerReady() { return marker() && !markerThrown() && markerStowStart == 0; }

    static void beginMarkerThrow() {
        if (!markerReady()) return;
        markerThrowStart = Util.getMillis();
        var sound = SimpleSoundInstance.forUI(SoundEvents.CHAIN_HIT, 1.48f, .31f);
        Minecraft.getInstance().getSoundManager().play(sound);
    }
    static int requestGuide() {
        var player = Minecraft.getInstance().player;
        if (guideRequest != 0 || player == null || !player.isAlive() || player.isSpectator()) return 0;
        guideSlot = player.getInventory().selected;
        guideHeldItem = player.getMainHandItem().getItem();
        lastGuideRequest = lastGuideRequest == Integer.MAX_VALUE ? 1 : lastGuideRequest + 1;
        guideRequest = lastGuideRequest;
        return guideRequest;
    }

    static boolean stowGuide() {
        if (guideRequest == 0) return false;
        StreakNetwork.stowGuide();
        receive(StreakRewards.MORTAR.id(), 0, guideRequest);
        // Another call-in may have taken the input lock while this equip was awaiting a reply.
        return !active() && !StreakClient.hasRemoteView();
    }

    private static boolean guideHandChanged(Minecraft client) {
        return client.player == null || client.player.getInventory().selected != guideSlot
                || client.player.getMainHandItem().getItem() != guideHeldItem;
    }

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
        if (guideRequest != 0) {
            if (client.player == null || !client.player.isAlive() || client.player.isSpectator()) receive(null, 0);
            else if (guideHandChanged(client)) stowGuide();
        }
        if (pendingTablet != null && (now > pendingTabletUntil || client.player == null || !client.player.isAlive())) {
            receive(null, 0);
        }
        if (closingTablet && (client.player == null || !client.player.isAlive() || now - started >= duration)) {
            receive(null, 0);
        }
        if (marker() && (client.player == null || !client.player.isAlive() || client.player.isSpectator()
                || markerReleased && now - markerThrowStart >= MARKER_THROW_MILLIS
                || markerStowStart != 0 && now - markerStowStart >= MARKER_STOW_MILLIS)) receive(null, 0);
    }

    static void receive(ResourceLocation id, int ticks) {
        receive(id, ticks, 0);
    }

    static void receive(ResourceLocation id, int ticks, int request) {
        if (marker() && ticks == 0 && StreakRewards.CARE_PACKAGE.id().equals(id)) {
            if (markerThrown()) markerReleased = true;
            else if (markerStowStart == 0) {
                markerStowStart = Util.getMillis();
                var sound = SimpleSoundInstance.forUI(SoundEvents.ARMOR_EQUIP_LEATHER, 0.96f, .27f);
                Minecraft.getInstance().getSoundManager().play(sound);
            }
            return;
        }
        if (id == null) {
            guideRequest = 0;
            guideHeldItem = null;
        } else if (id.equals(StreakRewards.MORTAR.id())) {
            // An older equip or close can arrive after the player has already stowed and re-equipped.
            if (request == 0 || request != guideRequest) return;
            if (ticks == 0) {
                guideRequest = 0;
                guideHeldItem = null;
                if (!guiding()) return;
            } else if (guideHandChanged(Minecraft.getInstance())) {
                stowGuide();
                return;
            }
        }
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
        markerThrowStart = 0;
        markerStowStart = 0;
        markerReleased = false;
        aiming = false;
        startAimBlend = 0;
        aimChanged = started;
        if (marker()) {
            var sound = SimpleSoundInstance.forUI(SoundEvents.ARMOR_EQUIP_LEATHER, 1.18f, .46f);
            Minecraft.getInstance().getSoundManager().play(sound);
        }
        ClientRewardInput.syncLocks();
    }

    static void announce(ResourceLocation id, boolean ally, String user) {
        String suffix = id.getPath() + (ally ? ".ally" : ".enemy");
        var client = Minecraft.getInstance();
        var sound = SoundEvent.createVariableRangeEvent(KillstreakMod.id("radio." + suffix));
        if (id.equals(StreakRewards.ATTACK_DRONE.id()) || id.equals(StreakRewards.MORTAR.id())
                || id.equals(StreakRewards.HELICOPTER.id()) || id.equals(StreakRewards.GUNSHIP.id()) || id.equals(StreakRewards.ROVER.id())
                || id.equals(StreakRewards.CARE_PACKAGE.id())) {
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
        if (marker()) {
            drawMarker(client, event);
            return;
        }
        float scope = aimBlend();
        if (scope > GUIDE_OPTICS_HANDOFF) return;
        float progress = Mth.clamp((Util.getMillis() - started) / (float) duration, 0, 1);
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
        float raise = Math.min(scope / GUIDE_OPTICS_HANDOFF, 1f);
        if (guiding()) {
            // Bring the eyecup centre (+.053, +.040) onto the crosshair as the optics take over.
            pose.translate(Mth.lerp(raise, .060, -.053), Mth.lerp(raise, -.79 + lift * .49, -.040),
                    Mth.lerp(raise, -.78, -.40));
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
            pose.mulPose(Axis.XP.rotationDegrees(10 * (1 - raise)));
            pose.mulPose(Axis.YP.rotationDegrees(-12 * (1 - raise)));
            pose.mulPose(Axis.ZP.rotationDegrees(3 * (1 - raise)));
            arm(client, mesh, HumanoidArm.LEFT, -.139f, -.061f, .017f, -58, -48);
            arm(client, mesh, HumanoidArm.RIGHT, .162f, -.060f, .015f, -61, 46);
            EquipmentModel.drawGuide(mesh);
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

    private static void drawMarker(Minecraft client, RenderHandEvent event) {
        var pose = event.getPoseStack();
        var mesh = new RewardMeshes(client.getBlockRenderer(), pose, event.getMultiBufferSource(), event.getPackedLight());
        long now = Util.getMillis();
        float equip = smooth((now - started) / 380f);
        if (markerStowStart != 0) equip *= 1 - smooth((now - markerStowStart) / (float) MARKER_STOW_MILLIS);
        float time = markerThrown() ? now - markerThrowStart : 0;
        float cock = smooth(time / 112f) * (1 - smooth((time - 118) / 142f));
        float swing = smooth((time - 104) / 153f);
        float recover = smooth((time - MARKER_RELEASE_MILLIS) / (MARKER_THROW_MILLIS - MARKER_RELEASE_MILLIS));
        float idle = Mth.sin(now % 3600 * Mth.TWO_PI / 3600f) * .014f;
        pose.pushPose();
        pose.translate(.24 + .134 * cock - .145 * swing + .10 * recover,
                -.76 + .49 * equip + idle + .08 * cock + .23 * swing - .54 * recover,
                -.78 + .19 * cock - .38 * swing + .25 * recover);
        pose.mulPose(Axis.XP.rotationDegrees(-12 - 36 * cock + 67 * swing - 34 * recover));
        pose.mulPose(Axis.ZP.rotationDegrees(-14 - 24 * cock + 20 * swing));
        arm(client, mesh, HumanoidArm.RIGHT, .103f, -.074f, .029f, -64 + 11 * swing, 28 - 17 * swing);
        if (!markerReleased) CarePackageRenderer.drawMarker(mesh);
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
        GuideOptics.draw(gui, width, height, aimBlend());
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
