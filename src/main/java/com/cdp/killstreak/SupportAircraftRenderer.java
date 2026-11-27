package com.cdp.killstreak;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.client.model.SlotModel;
import com.tacz.guns.client.resource.GunDisplayInstance;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.Blocks;
import org.joml.Vector3f;
import org.joml.Quaternionf;

final class SupportAircraftRenderer extends EntityRenderer<SupportAircraft> {
    private static final int METAL = 0x687374, DARK = 0x313A3D, GLASS = 0x355261, EDGE = 0x9B9F96;
    private static final RenderType AIRFRAME = RenderType.entityCutoutNoCull(
            KillstreakMod.id("textures/entity/airframe_wear.png"));
    private static final SlotModel MUZZLE_FLASH = new SlotModel(true);
    private final BlockRenderDispatcher blocks;

    SupportAircraftRenderer(EntityRendererProvider.Context context) {
        super(context);
        blocks = context.getBlockRenderDispatcher();
        shadowRadius = .65f;
    }

    @Override public ResourceLocation getTextureLocation(SupportAircraft aircraft) { return InventoryMenu.BLOCK_ATLAS; }

    @Override public boolean shouldRender(SupportAircraft aircraft, Frustum frustum, double x, double y, double z) {
        if (aircraft.gunship() && DroneCamera.active() && StreakClient.remoteEntityId() == aircraft.getId()
                && DroneCamera.gunshipIntro() < DroneCamera.GUNSHIP_EXTERIOR_END) return true;
        return super.shouldRender(aircraft, frustum, x, y, z)
                || aircraft.gunship() && aircraft.shouldRender(x, y, z)
                && frustum.isVisible(aircraft.getBoundingBox().inflate(2.65, 1.55, 2.30));
    }

    @Override public void render(SupportAircraft aircraft, float yaw, float partial, PoseStack pose, MultiBufferSource buffer, int light) {
        float heading = Mth.rotLerp(partial, aircraft.yRotO, aircraft.getYRot());
        float age = aircraft.tickCount + partial;
        pose.pushPose();
        pose.translate(0, aircraft.gunship() ? .42 : aircraft.strikeJet() || aircraft.strikeBomb() ? 0 : HindRig.HEIGHT_OFFSET, 0);
        pose.mulPose(Axis.YP.rotationDegrees(180 - heading));
        if (aircraft.gunship()) {
            pose.translate(0, GunshipFlyby.aircraftLift(age), 0);
            pose.mulPose(Axis.ZP.rotationDegrees(GunshipFlyby.aircraftRoll(age)));
            pose.mulPose(Axis.XP.rotationDegrees(GunshipFlyby.aircraftPitch(age)));
            EquipmentModel.drawGunship(new RewardMeshes(blocks, pose, buffer, light), aircraft, partial, age);
        } else if (aircraft.strikeJet()) {
            strikeJet(new RewardMeshes(blocks, pose, buffer, light));
        } else if (aircraft.strikeBomb()) {
            pose.mulPose(Axis.XP.rotationDegrees(-aircraft.getViewXRot(partial)));
            strikeBomb(new RewardMeshes(blocks, pose, buffer, light));
        } else {
            HindModel.draw(pose, buffer, light, age);
        }
        pose.popPose();
        if (aircraft.getType() == KillstreakMod.HELICOPTER.get()) drawHindFlash(aircraft, heading, pose, buffer);
        super.render(aircraft, yaw, partial, pose, buffer, light);
    }

    private static final Section[] STRIKE_JET_HULL = {
            new Section(-2.93f, .016f, .022f, .04f),
            new Section(-2.35f, .21f, .18f, .07f),
            new Section(-1.85f, .35f, .33f, .08f),
            new Section(-1.06f, .44f, .43f, .13f),
            new Section(-.49f, .52f, .32f, .05f),
            new Section(.55f, .48f, .31f, .02f),
            new Section(1.45f, .37f, .30f, .03f),
            new Section(2.25f, .25f, .24f, .09f)
    };
    private static final Section[] BOMB_BODY = {
            new Section(-.29f, .011f, .011f, 0), new Section(-.16f, .078f, .078f, 0),
            new Section(.07f, .079f, .079f, 0), new Section(.26f, .045f, .045f, 0)
    };

    private static void strikeJet(RewardMeshes mesh) {
        hull(mesh, STRIKE_JET_HULL, 0x69737A, 18, 2, 4);
        var p = mesh.pose();
        p.pushPose();
        p.translate(0, -.31, -.65);
        hull(mesh, new Section[]{new Section(-.56f, .25f, .14f, 0), new Section(-.22f, .31f, .19f, 0),
                new Section(.68f, .31f, .19f, 0), new Section(1.05f, .23f, .13f, 0)}, DARK, 12, -1, -1);
        p.popPose();
        for (int side : new int[]{-1, 1}) {
            wing(mesh, side * .34f, side * 1.34f, side * 2.39f, -1.02f, .29f, .86f, .79f, -.05f, .115f, METAL);
            wing(mesh, side * .21f, side * .81f, side * 1.22f, 1.12f, 1.84f, 2.22f, 2.25f, .08f, .083f, METAL);
            mesh.box(Blocks.DEEPSLATE_TILES, side * 1.73f - .036f, -.17f, .27f, .072f, .13f, .51f);
            mesh.lit(side < 0 ? Blocks.RED_TERRACOTTA : Blocks.LIME_TERRACOTTA,
                    side * 2.36f - .023f, -.05f, .50f, .046f, .045f, .12f);
        }
        p.pushPose();
        p.translate(0, .19, .96);
        p.mulPose(Axis.ZP.rotationDegrees(90));
        wing(mesh, 0, .73f, 1.23f, -.33f, .51f, 1.06f, 1.11f, 0, .10f, METAL);
        p.popPose();
        mesh.lit(Blocks.ORANGE_TERRACOTTA, -.105f, -.003f, 2.24f, .21f, .19f, .025f);
    }

    private static void strikeBomb(RewardMeshes mesh) {
        hull(mesh, BOMB_BODY, 0x686857, 10, -1, -1);
        for (int fin = 0; fin < 4; fin++) {
            mesh.box(Blocks.GRAY_TERRACOTTA, -.012f, .026f, .113f, .024f, .086f, .13f);
            mesh.pose().mulPose(Axis.ZP.rotationDegrees(90));
        }
    }

    private static void drawHindFlash(SupportAircraft aircraft, float heading, PoseStack pose, MultiBufferSource buffer) {
        var direction = aircraft.muzzleFlash();
        if (direction.lengthSqr() < 1e-6) return;
        var flash = TimelessAPI.getGunDisplay(DefaultAssets.DEFAULT_GUN_DISPLAY_ID, AircraftWeapons.MACHINE_GUN_DISPLAY)
                .map(GunDisplayInstance::getMuzzleFlash).orElse(null);
        if (flash == null) return;
        var muzzle = HindRig.muzzleOffset(heading);
        pose.pushPose();
        pose.translate(muzzle.x, muzzle.y, muzzle.z);
        pose.mulPose(new Quaternionf().rotationTo(0, 0, -1, (float) direction.x, (float) direction.y, (float) direction.z));
        float size = .63f * flash.getScale();
        pose.scale(size, size, size);
        pose.translate(0, -1, 0);
        MUZZLE_FLASH.renderToBuffer(pose, buffer.getBuffer(RenderType.entityTranslucent(flash.getTexture())),
                LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 1, 1, 1, 1);
        pose.popPose();
    }

    record Section(float z, float rx, float ry, float y) {}
    private record Point(float x, float y, float z) {}

    static void hull(RewardMeshes mesh, Section[] profile, int color, int sides, int glassStart, int glassEnd) {
        var v = mesh.buffers().getBuffer(AIRFRAME);
        int last = profile.length - 1;
        for (int s = 0; s < last; s++) {
            for (int i = 0; i < sides; i++) {
                float turn = i / (float) sides, next = (i + 1) / (float) sides;
                double a = turn * Math.PI * 2, b = next * Math.PI * 2;
                boolean glass = s >= glassStart && s < glassEnd && Math.sin((a + b) / 2) > .35;
                boolean frame = glass && ((s == glassStart + 1 && glassEnd - glassStart == 3)
                        || i == 2 || i == sides / 2 - 3);
                int tint = frame ? shade(color, .72) : glass ? 0x426479 : color;
                hullVertex(mesh, v, profile, s, a, turn, tint, glass && !frame);
                hullVertex(mesh, v, profile, s, b, next, tint, glass && !frame);
                hullVertex(mesh, v, profile, s + 1, b, next, tint, glass && !frame);
                hullVertex(mesh, v, profile, s + 1, a, turn, tint, glass && !frame);
                if (s == 0) cap(mesh, v, profile[0], a, b, false);
                if (s == last - 1) cap(mesh, v, profile[last], a, b, true);
            }
        }
    }

    private static void hullVertex(RewardMeshes mesh, VertexConsumer v, Section[] profile, int index,
                                   double angle, float turn, int color, boolean glass) {
        var section = profile[index];
        var prev = profile[Math.max(0, index - 1)];
        var next = profile[Math.min(profile.length - 1, index + 1)];
        Point pos = ring(section, angle), back = ring(prev, angle), front = ring(next, angle);
        float nx = (float) Math.cos(angle) * section.ry(), ny = (float) Math.sin(angle) * section.rx();
        var normal = new Vector3f(nx, ny, -(nx * (front.x - back.x) + ny * (front.y - back.y)) / (next.z - prev.z)).normalize();
        float u = (section.z - profile[0].z) / (profile[profile.length - 1].z - profile[0].z);
        int tint = glass ? color : shade(color, .88 + .12 * Math.sin(angle));
        surfaceVertex(mesh, v, tint, pos, normal, glass ? .997f : .025f + u * .923f,
                glass ? .997f : .02f + turn * .953f);
    }

    private static void cap(RewardMeshes mesh, VertexConsumer v, Section section, double a, double b, boolean rear) {
        var center = new Point(0, section.y, section.z);
        var normal = new Vector3f(0, 0, rear ? 1 : -1);
        texturedQuad(mesh, v, DARK, center, ring(section, a), ring(section, b), center, normal);
    }

    static void hull(PoseStack p, VertexConsumer v, Section[] profile, int color, int sides, int glassStart, int glassEnd) {
        for (int s = 0; s < profile.length - 1; s++) {
            Section from = profile[s], to = profile[s + 1];
            for (int i = 0; i < sides; i++) {
                double a = i * Math.PI * 2 / sides, b = (i + 1) * Math.PI * 2 / sides;
                double top = Math.sin((a + b) / 2);
                boolean glass = s >= glassStart && s < glassEnd && top > .35;
                int surface = shade(glass ? GLASS : color, .76 + top * .23 + Math.cos((a + b) / 2) * .10);
                if (glass && (i == 1 || i == sides / 2 - 2)) surface = shade(EDGE, .68);
                quad(p, v, surface, ring(from, a), ring(from, b), ring(to, b), ring(to, a));
                if (s == 0) quad(p, v, DARK, new Point(0, from.y(), from.z()), ring(from, b), ring(from, a),
                        new Point(0, from.y(), from.z()));
                if (s == profile.length - 2) quad(p, v, DARK, new Point(0, to.y(), to.z()), ring(to, a), ring(to, b),
                        new Point(0, to.y(), to.z()));
            }
        }
    }

    private static Point ring(Section section, double angle) {
        return new Point((float) (Math.cos(angle) * section.rx()), (float) (section.y() + Math.sin(angle) * section.ry()), section.z());
    }

    private static void wing(RewardMeshes mesh, float root, float mid, float end, float front, float endFront,
                             float back, float endBack, float y, float depth, int color) {
        var v = mesh.buffers().getBuffer(AIRFRAME);
        float middleFront = (front * 2 + endFront) / 3;
        float middleBack = (back * 2 + endBack) / 3;
        panel(mesh, v, color, new Point(root, y + depth, front), new Point(mid, y + depth * .64f, middleFront),
                new Point(mid, y + depth * .64f, middleBack), new Point(root, y + depth, back), depth);
        panel(mesh, v, color, new Point(mid, y + depth * .64f, middleFront), new Point(end, y + .01f, endFront),
                new Point(end, y + .01f, endBack), new Point(mid, y + depth * .64f, middleBack), depth);
    }

    private static void panel(RewardMeshes mesh, VertexConsumer v, int color, Point a, Point b, Point c, Point d, float depth) {
        Point e = low(a, depth), f = low(b, depth), g = low(c, depth), h = low(d, depth);
        float side = Math.signum(b.x - a.x);
        var top = new Vector3f((a.y - b.y) * side, Math.abs(b.x - a.x), 0).normalize();
        texturedQuad(mesh, v, color, a, b, c, d, top);
        texturedQuad(mesh, v, shade(color, .82), h, g, f, e, top.negate());
        texturedQuad(mesh, v, shade(color, .94), a, e, f, b, new Vector3f(0, 0, -1));
        texturedQuad(mesh, v, shade(color, .83), d, c, g, h, new Vector3f(0, 0, 1));
        texturedQuad(mesh, v, shade(color, .88), b, f, g, c, new Vector3f(side, 0, 0));
    }

    private static Point low(Point p, float depth) { return new Point(p.x(), p.y() - depth, p.z()); }

    private static void texturedQuad(RewardMeshes mesh, VertexConsumer v, int color, Point a, Point b, Point c,
                                     Point d, Vector3f normal) {
        texturedVertex(mesh, v, color, a, normal);
        texturedVertex(mesh, v, color, b, normal);
        texturedVertex(mesh, v, color, c, normal);
        texturedVertex(mesh, v, color, d, normal);
    }

    private static void texturedVertex(RewardMeshes mesh, VertexConsumer v, int color, Point point, Vector3f normal) {
        surfaceVertex(mesh, v, color, point, normal, .10f + Math.abs(point.x) * .170f,
                .43f + point.z * .114f);
    }

    private static void surfaceVertex(RewardMeshes mesh, VertexConsumer v, int color, Point point, Vector3f normal,
                                      float u, float texV) {
        var pose = mesh.pose().last();
        v.vertex(pose.pose(), point.x, point.y, point.z).color(color >>> 16 & 255, color >>> 8 & 255, color & 255, 255)
                .uv(u, texV).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(mesh.light())
                .normal(pose.normal(), normal.x, normal.y, normal.z).endVertex();
    }

    private static void quad(PoseStack p, VertexConsumer v, int color, Point a, Point b, Point c, Point d) {
        vertex(p, v, color, a);
        vertex(p, v, color, b);
        vertex(p, v, color, c);
        vertex(p, v, color, d);
    }

    private static void vertex(PoseStack p, VertexConsumer v, int color, Point point) {
        v.vertex(p.last().pose(), point.x(), point.y(), point.z()).color(color >>> 16 & 255, color >>> 8 & 255, color & 255, 255)
                .endVertex();
    }

    private static int shade(int color, double shade) {
        return (int) ((color >>> 16 & 255) * shade) << 16 | (int) ((color >>> 8 & 255) * shade) << 8 | (int) ((color & 255) * shade);
    }
}
