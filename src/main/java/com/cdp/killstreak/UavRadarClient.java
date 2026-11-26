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
    private static final int HEADER = 14;
    private static final int FRAME = 0xBE758887;
    private static final int TEXT = 0xFFE4F0ED;
    private static final int ALLY = 0xFF70C8D7;
    private static final int SELF = 0xFFF4F5EB;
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

    private static int size(int height) { return Math.min(98, Math.max(42, height / 3)); }

    static int bottom(int height) {
        return visible(Minecraft.getInstance()) ? EDGE + HEADER + size(height) : 0;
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
        int x = width - EDGE - side, y = EDGE + HEADER;
        if (view.jammed()) {
            drawInterference(client, graphics, x, y - HEADER, side, side + HEADER);
            return;
        }
        var font = client.font;
        long age = elapsed(client);
        boolean scanning = view.interval() > 0 && view.remaining() > age;
        graphics.fill(x, y - HEADER, x + side, y, 0xD21A2224);
        graphics.drawString(font, scanning ? Component.literal("UAV") : Component.translatable("hud.cdp_killstreak.radar"), x + 5, y - 10, TEXT, false);
        if (scanning) {
            String seconds = Long.toString((view.remaining() - age + 19) / 20);
            graphics.drawString(font, seconds, x + side - 5 - font.width(seconds), y - 10, TEXT, false);
        }
        graphics.drawCenteredString(font, "N", x + side / 2 + 4, y - 10, 0xFF9AAEAD);
        graphics.fill(x, y, x + side, y + side, 0xC90D1618);
        graphics.renderOutline(x, y, side, side, FRAME);

        int pad = 7;
        var player = client.player;
        var position = player.getPosition(partialTick);
        float span = Math.min(80, Math.max(view.width(), view.depth()));
        float scale = (side - 2f * pad) / span;
        float left = viewportOrigin(x, side, scale, view.width(), (float) position.x - view.minX(), pad);
        float top = viewportOrigin(y, side, scale, view.depth(), (float) position.z - view.minZ(), pad);
        int mapWidth = Math.max(1, Math.round(view.width() * scale));
        int mapDepth = Math.max(1, Math.round(view.depth() * scale));
        int mapX = Math.round(left), mapY = Math.round(top);
        graphics.enableScissor(x + 1, y + 1, x + side - 1, y + side - 1);
        TERRAIN.draw(graphics, mapX, mapY, mapWidth, mapDepth);
        graphics.renderOutline(mapX, mapY, mapWidth, mapDepth, 0x827A9691);
        float sweep = scanning ? Mth.clamp((view.scanAge() + age + partialTick) / view.interval(), 0, 1) : 0;
        if (scanning) {
            int scanY = mapY + Math.round(sweep * Math.max(0, mapDepth - 1));
            graphics.fill(mapX, scanY, mapX + mapWidth, scanY + 1, 0x8E61998C);
        }
        for (int i = 0; i < view.objectives().size(); i++) {
            var objective = view.objectives().get(i);
            int px = px(left, scale, objective.x()), py = py(top, scale, objective.z());
            graphics.fill(px - 4, py - 5, px + 5, py + 5, 0xD1192327);
            graphics.drawCenteredString(font, i == 0 ? "A" : "B", px, py - 4, i == 0 ? 0xFF96E3DC : 0xFFDDC2FC);
        }
        for (var ally : view.allies()) arrow(graphics, px(left, scale, ally.x()), py(top, scale, ally.z()), ally.yaw(), ALLY, false);
        if (scanning) {
            int enemyColor = (Math.round(255 * (1f - sweep * 0.8f)) << 24) | 0xFF6264;
            for (var enemy : view.enemies()) diamond(graphics, px(left, scale, enemy.x()), py(top, scale, enemy.z()), enemyColor);
        }
        if (view.tracked() != null) {
            int tx = px(left, scale, view.tracked().x()), ty = py(top, scale, view.tracked().z());
            graphics.renderOutline(tx - 4, ty - 4, 9, 9, 0xDFFF796C);
            diamond(graphics, tx, ty, 0xFFFF6969);
        }
        int ownX = px(left, scale, (float) position.x), ownY = py(top, scale, (float) position.z);
        if (player.isAlive() && !player.isSpectator() && ownX >= mapX && ownX <= mapX + mapWidth
                && ownY >= mapY && ownY <= mapY + mapDepth) {
            arrow(graphics, ownX, ownY, player.getViewYRot(partialTick), SELF, true);
        }
        graphics.disableScissor();
    }

    private static float viewportOrigin(int start, int side, float scale, float length, float position, int pad) {
        float pixels = length * scale;
        if (pixels <= side - 2 * pad) return start + (side - pixels) / 2;
        return start + Mth.clamp(side / 2f - position * scale, side - pad - pixels, pad);
    }

    private static void arrow(GuiGraphics graphics, int x, int y, float yaw, int color, boolean self) {
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.mulPose(Axis.ZP.rotationDegrees(yaw + 180));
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

    private static int px(float left, float scale, float x) { return Math.round(left + (x - view.minX()) * scale); }
    private static int py(float top, float scale, float z) { return Math.round(top + (z - view.minZ()) * scale); }

    private static void diamond(GuiGraphics graphics, int x, int y, int color) {
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.mulPose(Axis.ZP.rotationDegrees(45));
        graphics.fill(-2, -2, 2, 2, color);
        pose.popPose();
    }
}
