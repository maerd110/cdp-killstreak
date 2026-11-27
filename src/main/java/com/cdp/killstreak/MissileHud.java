package com.cdp.killstreak;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;

final class MissileHud {
    private static final int TEXT = 0xFFE6F2EF;
    private static final int ACTIVE = 0xFF85DACE;
    private static final int LINES = 0xAC9DC5BD;
    private static final int DARK = 0xDA101C21;

    private MissileHud() {}

    static void draw(GuiGraphics g, int width, int height, float partialTick) {
        var phase = StreakClient.remotePhase();
        if (phase.missile()) {
            AerialHud.draw(g, width, height, partialTick);
            return;
        }
        var client = Minecraft.getInstance();
        var font = client.font;
        int cx = width / 2, cy = height / 2;
        int margin = Math.max(9, width / 25);
        int edge = ACTIVE;
        g.fill(0, 0, width, height, 0x25213737);
        videoNoise(g, width, height);
        SensorMoire.draw(g, 0, 0, width, height, .86f);
        g.fillGradient(0, 0, width, 38, 0xDA101C21, 0x00101C21);
        g.fillGradient(0, height - 42, width, height, 0x00101C21, 0xDA101C21);
        g.fill(0, 0, 5, height, DARK);
        g.fill(width - 5, 0, width, height, DARK);
        bracket(g, margin, 30, width - margin, height - 26, 15, LINES);
        boolean rover = phase.groundControl();
        var feed = Component.translatable(rover ? "hud.cdp_killstreak.rover.feed" : "hud.cdp_killstreak.drone.feed");
        g.drawString(font, Component.literal("●").append(" ").append(feed), margin, 10, ACTIVE);
        if (phase.burstWeapon()) {
            g.drawCenteredString(font, Component.translatable("hud.cdp_killstreak.drone.ammo", StreakClient.remoteAmmo()), cx, 11, edge);
        }
        String clock = StreakClient.remoteSeconds() + " s";
        g.drawString(font, clock, width - margin - font.width(clock), 10, edge);

        float yaw = DroneCamera.viewYaw();
        drawHeading(g, cx, 39, Mth.floor(Mth.positiveModulo(yaw + 180, 360)));
        SensorMotion.draw(g, phase, yaw, DroneCamera.viewPitch(), edge, color -> drawReticle(g, cx, cy, color));

        var location = DroneCamera.position(partialTick);
        BlockPos column = BlockPos.containing(location);
        int altitude = client.level.hasChunkAt(column)
                ? Mth.ceil(location.y - client.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ())) : -1;
        int blocksPerSecond = Math.round(DroneCamera.speed() * 20f);
        if (rover) {
            var mode = Component.translatable("hud.cdp_killstreak.rover.manual");
            g.drawString(font, mode, margin + 6, cy, edge);
            RoverSightHud.diamond(g, margin + 10, cy + 17);
            g.drawString(font, Component.translatable("hud.cdp_killstreak.rover.barrel"), margin + 18, cy + 13, RoverSightHud.AMBER);
        } else {
            drawGauge(g, margin + 6, cy - 31, label("altitude"), altitude < 0 ? "—" : Math.max(0, altitude) + " b",
                    Math.max(0, altitude) / 95f, false, edge);
        }
        drawGauge(g, width - margin - 7, cy - 31, label("speed"), blocksPerSecond + " b/s",
                blocksPerSecond / 13f, true, edge);

        Component action = phase == RemotePhase.DRONE
                ? Component.translatable("hud.cdp_killstreak.drone.detonate", ClientRewardInput.PRIMARY.getTranslatedKeyMessage())
                : StreakClient.remoteAmmo() == 0 ? Component.translatable("hud.cdp_killstreak.drone.empty")
                : Component.translatable("hud.cdp_killstreak.drone.fire", ClientRewardInput.PRIMARY.getTranslatedKeyMessage());
        if (rover) {
            var modeSwitch = Component.translatable("hud.cdp_killstreak.rover.switch", ClientRewardInput.CANNON.getTranslatedKeyMessage());
            action = StreakClient.remoteWeapon() == 1 ? modeSwitch : action.copy().append("   ").append(modeSwitch);
        }
        g.drawCenteredString(font, action, cx, height - 23, edge);
        if (rover) RoverSightHud.draw(g);
    }

    private static void videoNoise(GuiGraphics g, int width, int height) {
        int frame = (int) (Util.getMillis() / 83L);
        for (int y = 0; y < height; y += 3) g.fill(0, y, width, y + 1, 0x19121B1C);
        var noise = new java.util.Random(frame);
        for (int i = 0; i < 35; i++) {
            int x = noise.nextInt(width);
            int y = noise.nextInt(height);
            g.fill(x, y, Math.min(width, x + noise.nextInt(7) + 1), y + 1, i % 2 == 0 ? 0x247C9590 : 0x29070A0B);
        }
    }

    private static void drawHeading(GuiGraphics g, int cx, int y, int degrees) {
        var font = Minecraft.getInstance().font;
        for (int n = -5; n <= 5; n++) {
            int x = cx + n * 10;
            g.fill(x, y, x + 1, y + (n % 2 == 0 ? 5 : 3), LINES);
        }
        g.fill(cx - 13, y + 5, cx + 14, y + 17, DARK);
        g.drawCenteredString(font, Integer.toString(degrees) + "°", cx, y + 7, TEXT);
    }

    private static void drawReticle(GuiGraphics g, int x, int y, int color) {
        int lines = color >>> 24 < 120 ? color : LINES;
        bracket(g, x - 25, y - 25, x + 25, y + 25, 8, color);
        g.fill(x - 14, y, x - 5, y + 1, lines);
        g.fill(x + 6, y, x + 15, y + 1, lines);
        g.fill(x, y - 14, x + 1, y - 5, lines);
        g.fill(x, y + 6, x + 1, y + 15, lines);
        g.fill(x, y, x + 1, y + 1, color);
    }

    private static void drawGauge(GuiGraphics g, int x, int y, Component name, String value, float fraction, boolean right, int color) {
        var font = Minecraft.getInstance().font;
        int direction = right ? -1 : 1;
        for (int i = 0; i <= 8; i++) {
            int end = x + direction * (i % 2 == 0 ? 8 : 4);
            g.fill(Math.min(x, end), y + i * 8, Math.max(x, end), y + i * 8 + 1, LINES);
        }
        int marker = y + Math.round((1 - Mth.clamp(fraction, 0, 1)) * 64);
        g.fill(x - 1, marker - 1, x + 2, marker + 2, color);
        g.drawString(font, name, right ? x - font.width(name) : x, y - 13, TEXT);
        g.drawString(font, value, right ? x - font.width(value) : x, y + 71, color);
    }

    private static void bracket(GuiGraphics g, int left, int top, int right, int bottom, int size, int color) {
        for (int x : new int[] {left, right}) {
            int next = x == left ? x + size : x - size;
            g.fill(Math.min(x, next), top, Math.max(x, next) + 1, top + 1, color);
            g.fill(Math.min(x, next), bottom, Math.max(x, next) + 1, bottom + 1, color);
            g.fill(x, top, x + 1, top + size, color);
            g.fill(x, bottom - size, x + 1, bottom, color);
        }
    }

    private static Component label(String key, Object... args) { return Component.translatable("hud.cdp_killstreak.missile." + key, args); }
}
