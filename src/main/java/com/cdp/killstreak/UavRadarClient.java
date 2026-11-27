package com.cdp.killstreak;

import net.minecraft.Util;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.gui.overlay.ForgeGui;

final class UavRadarClient {
    private static final int EDGE = 8;
    private static final int FRAME = 0xBE758887;
    private static final int ALLY = 0xFF70C8D7;
    private static final int SELF = 0xFFF4F5EB;
    private static final int OUTSIDE = 0xFF92393C;
    private static final ResourceLocation STATIC = KillstreakMod.id("textures/gui/radar_static.png");
    private static final int STATIC_SIDE = 64;
    private static final int STATIC_FRAMES = 8;
    private static final RadarTerrain TERRAIN = new RadarTerrain();
    private static UavRadarPacket view = UavRadarPacket.CLEAR;
    private static long receivedAt;

    private UavRadarClient() {}

    static void receive(UavRadarPacket update) {
        if (update.dimension() == null) {
            TERRAIN.close();
            RewardNotices.clear();
        }
        view = update;
        var level = Minecraft.getInstance().level;
        receivedAt = level == null ? 0 : level.getGameTime();
    }

    static void tick(Minecraft client) {
        if (visible(client) && !view.jammed() && !DroneCamera.active()) TERRAIN.tick(client.level, view);
    }

    static boolean insideMap(Vec3 position) {
        return view.dimension() == null || view.jammed() || position.x >= view.minX() - .25
                && position.x <= view.minX() + view.width() + .25 && position.z >= view.minZ() - .25
                && position.z <= view.minZ() + view.depth() + .25;
    }

    private static int size(int height) { return Mth.clamp(height / 3 + 14, 56, 112); }

    static int bottom(int height) {
        return visible(Minecraft.getInstance()) ? EDGE + size(height) : 0;
    }

    private static long elapsed(Minecraft client) { return Math.max(0, client.level.getGameTime() - receivedAt); }

    private static boolean visible(Minecraft client) {
        return view.dimension() != null && client.level != null && client.player != null
                && !client.options.hideGui && view.dimension().equals(client.level.dimension().location());
    }

    static void draw(ForgeGui gui, GuiGraphics graphics, float partialTick, int width, int height) {
        var client = Minecraft.getInstance();
        if (!visible(client)) return;
        int side = size(height);
        int x = width - EDGE - side, y = EDGE;
        if (view.jammed()) {
            drawInterference(client, graphics, x, y, side, side);
            return;
        }
        long age = elapsed(client);
        boolean scanning = view.interval() > 0 && view.remaining() > age;
        graphics.fill(x, y, x + side, y + side, OUTSIDE);
        graphics.renderOutline(x, y, side, side, FRAME);

        var player = client.player;
        var position = player.getPosition(partialTick);
        int originX = Mth.floor(position.x), originZ = Mth.floor(position.z);
        float rotation = 180f - player.getViewYRot(partialTick);
        var pose = graphics.pose();
        graphics.enableScissor(x + 1, y + 1, x + side - 1, y + side - 1);
        pose.pushPose();
        pose.translate(x + side / 2f, y + side / 2f, 0);
        pose.pushPose();
        pose.mulPose(Axis.ZP.rotationDegrees(rotation));
        pose.translate(originX - position.x, originZ - position.z, 0);

        // One map unit is one block and one GUI pixel, even on rectangular arenas.
        int arenaX = Math.round(view.minX()) - originX, arenaZ = Math.round(view.minZ()) - originZ;
        int left = Mth.clamp(arenaX, -side, side), top = Mth.clamp(arenaZ, -side, side);
        int right = Mth.clamp(arenaX + Math.round(view.width()), -side, side);
        int bottom = Mth.clamp(arenaZ + Math.round(view.depth()), -side, side);
        if (left < right && top < bottom) {
            graphics.fill(left, top, right, bottom, RadarTerrain.BELOW);
            TERRAIN.draw(graphics, originX, originZ);
            float sweep = scanning ? Mth.clamp((view.scanAge() + age + partialTick) / view.interval(), 0, 1) : 0;
            drawContacts(graphics, originX, originZ, rotation, scanning, sweep, left, top, right, bottom);

            // Clip symbols that straddle the rotated arena boundary as well as the terrain.
            pose.translate(0, 0, 1);
            if (left > -side) graphics.fill(-side, -side, left, side, OUTSIDE);
            if (right < side) graphics.fill(right, -side, side, side, OUTSIDE);
            if (top > -side) graphics.fill(left, -side, right, top, OUTSIDE);
            if (bottom < side) graphics.fill(left, bottom, right, side, OUTSIDE);
        }
        pose.popPose();
        pose.translate(0, 0, 2);
        if (player.isAlive() && !player.isSpectator()) arrow(graphics, SELF, true);
        pose.popPose();
        graphics.disableScissor();
    }

    private static void drawContacts(GuiGraphics graphics, int originX, int originZ, float rotation,
                                     boolean scanning, float sweep, int left, int top, int right, int bottom) {
        var pose = graphics.pose();
        if (scanning) {
            int scanZ = Math.round(view.minZ()) - originZ + Math.round(sweep * Math.max(0, view.depth() - 1));
            if (scanZ >= top && scanZ < bottom) graphics.fill(left, scanZ, right, scanZ + 1, 0x8E61998C);
        }
        for (int i = 0; i < view.objectives().size(); i++) {
            placeMarker(graphics, view.objectives().get(i), originX, originZ, -rotation);
            graphics.fill(-4, -5, 5, 5, 0xD1192327);
            graphics.drawCenteredString(Minecraft.getInstance().font, i == 0 ? "A" : "B", 0, -4,
                    i == 0 ? 0xFF96E3DC : 0xFFDDC2FC);
            pose.popPose();
        }
        for (var ally : view.allies()) {
            placeMarker(graphics, ally, originX, originZ, ally.yaw() + 180f);
            arrow(graphics, ALLY, false);
            pose.popPose();
        }
        if (scanning) {
            int enemyColor = (Math.round(255 * (1f - sweep * 0.8f)) << 24) | 0xFF6264;
            for (var enemy : view.enemies()) {
                placeMarker(graphics, enemy, originX, originZ, -rotation);
                diamond(graphics, enemyColor);
                pose.popPose();
            }
        }
        if (view.tracked() != null) {
            placeMarker(graphics, view.tracked(), originX, originZ, -rotation);
            graphics.renderOutline(-4, -4, 9, 9, 0xDFFF796C);
            diamond(graphics, 0xFFFF6969);
            pose.popPose();
        }
    }

    private static void placeMarker(GuiGraphics graphics, UavRadarPacket.Point point, int originX, int originZ, float angle) {
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate((double) point.x() - originX, (double) point.z() - originZ, 0);
        pose.mulPose(Axis.ZP.rotationDegrees(angle));
    }

    private static void arrow(GuiGraphics graphics, int color, boolean self) {
        var pose = graphics.pose();
        pose.pushPose();
        if (!self) pose.scale(.75f, .75f, 1);
        graphics.fill(-1, -4, 1, 3, color);
        graphics.fill(-2, -1, 2, 2, color);
        graphics.fill(-3, 1, 3, 3, color);
        pose.popPose();
    }

    private static void drawInterference(Minecraft client, GuiGraphics graphics, int x, int y, int width, int height) {
        long now = Util.getMillis();
        int frame = (int) (now / 85 % STATIC_FRAMES);
        graphics.fill(x, y, x + width, y + height, 0xFF1C2227);
        graphics.enableScissor(x + 1, y + 1, x + width - 1, y + height - 1);
        int band = (int) (now / 28 % 6);
        for (int part = 0; part < 6; part++) {
            int start = part * STATIC_SIDE / 6;
            int end = (part + 1) * STATIC_SIDE / 6;
            int top = y + part * height / 6;
            int bottom = y + (part + 1) * height / 6;
            int dx = part == band ? frame % 2 == 0 ? -3 : 3 : (frame + part) % 3 - 1;
            graphics.blit(STATIC, x - 3 + dx, top, width + 6, bottom - top, 0, frame * STATIC_SIDE + start,
                    STATIC_SIDE, end - start, STATIC_SIDE, STATIC_SIDE * STATIC_FRAMES);
        }
        int stripe = y + (int) (now / 33 % height);
        graphics.fill(x + 1, stripe, x + width - 1, stripe + 2, 0x267F8790);
        graphics.disableScissor();
        graphics.renderOutline(x, y, width, height, 0xCC8A7770);
        Component warning = Component.translatable("hud.cdp_killstreak.radar_jammed");
        int pill = Math.min(width - 4, client.font.width(warning) + 9);
        int center = x + width / 2, baseline = y + height / 2;
        graphics.fill(center - pill / 2, baseline - 7, center + (pill + 1) / 2, baseline + 7, 0xE5191D21);
        graphics.drawCenteredString(client.font, warning, center, baseline - 4, 0xFFE8D7CE);
    }

    private static void diamond(GuiGraphics graphics, int color) {
        var pose = graphics.pose();
        pose.pushPose();
        pose.mulPose(Axis.ZP.rotationDegrees(45));
        graphics.fill(-2, -2, 2, 2, color);
        pose.popPose();
    }
}
