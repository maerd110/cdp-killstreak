package com.cdp.killstreak;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;
import java.util.Random;

final class AerialHud {
    static final int TEXT = 0xFFE4F1DF, LIT = 0xFFB0E8B7, AMBER = 0xFFFFC779, PANEL = 0xC215211E;
    private static final int LINE = 0xB2C3E0BF;
    private static long sampledAt;
    private static int range = -1;

    private AerialHud() {}

    static void clear() {
        sampledAt = 0;
        range = -1;
    }

    static void draw(GuiGraphics g, int width, int height, float partialTick) {
        var client = Minecraft.getInstance();
        var font = client.font;
        var phase = StreakClient.remotePhase();
        boolean gunship = phase == RemotePhase.GUNSHIP;
        int x = width / 2, y = height / 2, margin = Mth.clamp(width / 19, 12, 44);
        float bearing = Mth.positiveModulo(DroneCamera.viewYaw() + 180, 360);
        float depression = DroneCamera.viewPitch();
        int speed = Math.round(DroneCamera.speed() * 20);
        var position = DroneCamera.position(partialTick);
        BlockPos column = BlockPos.containing(position);
        int altitude = client.level.hasChunkAt(column) ? Math.max(0, Mth.ceil(position.y
                - client.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ()))) : -1;
        updateRange(client, position, depression);

        backdrop(g, width, height);
        SensorMoire.draw(g, 0, 0, width, height, .78f);
        brackets(g, margin - 6, 9, width - margin + 6, height - 11, 11, LINE);
        MissileTargetHud.draw(g, width, height);
        var title = gunship ? gunship("optics") : missile("feed");
        int statusColor = phase == RemotePhase.ARMED || phase == RemotePhase.BOOSTED
                || gunship && (StreakClient.remoteAmmo() == 0 || StreakClient.remoteCooldown() > 4) ? AMBER : LIT;
        var status = gunship ? gunship(StreakClient.remoteAmmo() == 0 ? "empty" :
                StreakClient.remoteCooldown() > 4 ? "cycling" : "ready")
                : missile(switch (phase) {
                    case ARMED -> "armed";
                    case BOOSTED -> "boosted";
                    default -> "diving";
                });
        g.fill(margin, 15, margin + 3, 18, LIT);
        g.drawString(font, title, margin + 8, 12, TEXT);
        g.drawString(font, status, margin + 8, 25, statusColor);
        String clock = String.format(Locale.ROOT, "%02d:%02d", StreakClient.remoteSeconds() / 60, StreakClient.remoteSeconds() % 60);
        g.drawString(font, clock, width - margin - font.width(clock), 12, TEXT);
        compass(g, x, 31, bearing, Math.min(84, width / 7));

        tape(g, margin + 15, y, altitude, 20, label("agl"), altitude < 0 ? "—" : blocks(altitude), false);
        tape(g, width - margin - 15, y, Math.round(depression), 5,
                label("depression"), Math.round(depression) + "°", true);
        int reticleSpan = gunship ? 21 + StreakClient.remoteWeapon() * 5 : phase == RemotePhase.BOOSTED ? 19 : 24;
        SensorMotion.draw(g, phase, bearing, depression, range >= 0 ? LIT : LINE,
                tint -> reticle(g, x, y, reticleSpan, tint));

        var measured = label("range", range < 0 ? "—" : blocks(range));
        int rangeWidth = font.width(measured) / 2 + 7, rangeY = y + 39;
        g.fill(x - rangeWidth, rangeY - 2, x + rangeWidth + 1, rangeY + 11, PANEL);
        g.drawCenteredString(font, measured, x, rangeY, range < 0 ? TEXT : LIT);

        var speedText = label("speed", speed);
        g.drawString(font, speedText, width - margin - font.width(speedText), height - 38, LIT);
        if (gunship) {
            GunshipHud.drawAmmunition(g, margin, height - 47);
        } else {
            var key = ClientRewardInput.PRIMARY.getTranslatedKeyMessage();
            var action = switch (phase) {
                case ARMED -> missile("launch", key);
                case DIVING -> missile("boost", key);
                default -> missile("impact");
            };
            g.drawCenteredString(font, action, x, height - 17, statusColor);
        }
    }

    private static void updateRange(Minecraft client, Vec3 from, float depression) {
        long now = Util.getMillis();
        if (now - sampledAt < 80) return;
        sampledAt = now;
        Vec3 to = from.add(Vec3.directionFromRotation(depression, DroneCamera.viewYaw()).scale(1536));
        var hit = client.level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, client.player));
        range = hit.getType() == HitResult.Type.BLOCK && client.level.hasChunkAt(hit.getBlockPos())
                ? Mth.floor(from.distanceTo(hit.getLocation())) : -1;
    }

    private static void backdrop(GuiGraphics g, int width, int height) {
        g.drawManaged(() -> {
            g.fill(0, 0, width, height, 0x12172520);
            int fade = Math.min(75, height / 3);
            g.fillGradient(0, 0, width, fade, 0xDA081411, 0x00081411);
            g.fillGradient(0, height - fade, width, height, 0x00081411, 0xDA081411);
            for (int y = 0; y < height; y += 3) g.fill(0, y, width, y + 1, 0x1408110D);
            var noise = new Random(Util.getMillis() / 100L);
            for (int i = 0; i < 38; i++) {
                int x = noise.nextInt(width), y = noise.nextInt(height);
                g.fill(x, y, Math.min(width, x + 2 + noise.nextInt(5)), y + 1, 0x216E8C75);
            }
        });
    }

    private static void compass(GuiGraphics g, int x, int y, float bearing, int span) {
        var font = Minecraft.getInstance().font;
        g.fillGradient(x - span, y - 9, x + span, y + 12, 0xB2101C16, 0x3C101C16);
        int base = Mth.floor(bearing / 5) * 5;
        for (int offset = -35; offset <= 35; offset += 5) {
            int degree = base + offset;
            int mark = x + Math.round((degree - bearing) * 2);
            if (mark <= x - span + 3 || mark >= x + span - 3) continue;
            boolean major = degree % 15 == 0;
            g.fill(mark, y, mark + 1, y + (major ? 7 : 4), LINE);
            if (!major || Math.abs(mark - x) < 15) continue;
            int course = Math.floorMod(degree, 360);
            String label = switch (course) {
                case 0 -> "N";
                case 90 -> "E";
                case 180 -> "S";
                case 270 -> "W";
                default -> Integer.toString(course);
            };
            g.drawCenteredString(font, label, mark, y - 12, TEXT);
        }
        g.fill(x - 5, y + 9, x + 6, y + 10, LIT);
        g.fill(x, y + 4, x + 1, y + 10, LIT);
        g.fill(x - 17, y + 12, x + 18, y + 25, PANEL);
        g.drawCenteredString(font, String.format(Locale.ROOT, "%03d°", Math.floorMod(Math.round(bearing), 360)),
                x, y + 14, LIT);
    }

    private static void tape(GuiGraphics g, int x, int y, int value, int step, Component label, String reading, boolean right) {
        var font = Minecraft.getInstance().font;
        var direction = right ? -1 : 1;
        int panelX = right ? x - 33 : x - 6;
        g.fillGradient(panelX, y - 41, panelX + 39, y + 41, 0x3713211B, 0x7A13211B);
        g.drawString(font, label, right ? x - font.width(label) : x, y - 53, TEXT);
        if (value >= 0) {
            int base = value / step * step;
            for (int i = -4; i <= 4; i++) {
                int mark = base + i * step;
                int row = y + Math.round((value - mark) * 10f / step);
                if (mark < 0 || row < y - 38 || row > y + 38) continue;
                boolean major = mark % (step * 2) == 0;
                int end = x + direction * (major ? 8 : 4);
                g.fill(Math.min(x, end), row, Math.max(x, end) + 1, row + 1, LINE);
                if (!major || Math.abs(row - y) < 10) continue;
                String tick = Integer.toString(mark);
                g.drawString(font, tick, right ? end - font.width(tick) - 2 : end + 2, row - 3, TEXT);
            }
        }
        int textX = right ? x - font.width(reading) + 3 : x - 3;
        g.fill(textX - 3, y - 6, textX + font.width(reading) + 4, y + 7, PANEL);
        g.drawString(font, reading, textX, y - 3, LIT);
    }

    private static void reticle(GuiGraphics g, int x, int y, int span, int tint) {
        brackets(g, x - span, y - span, x + span, y + span, 8, tint);
        g.fill(x - span - 8, y, x - 7, y + 1, tint);
        g.fill(x + 8, y, x + span + 9, y + 1, tint);
        g.fill(x, y - 15, x + 1, y - 7, tint);
        g.fill(x, y + 8, x + 1, y + 16, tint);
        g.renderOutline(x - 2, y - 2, 5, 5, tint);
    }

    private static void brackets(GuiGraphics g, int left, int top, int right, int bottom, int arm, int color) {
        for (int row : new int[]{top, bottom}) {
            g.fill(left, row, left + arm, row + 1, color);
            g.fill(right - arm + 1, row, right + 1, row + 1, color);
        }
        for (int side : new int[]{left, right}) {
            g.fill(side, top, side + 1, top + arm, color);
            g.fill(side, bottom - arm + 1, side + 1, bottom + 1, color);
        }
    }

    private static String blocks(int amount) { return label("blocks", amount).getString(); }
    private static Component label(String key, Object... args) { return Component.translatable("hud.cdp_killstreak.aerial." + key, args); }
    private static Component missile(String key, Object... args) { return Component.translatable("hud.cdp_killstreak.missile." + key, args); }
    private static Component gunship(String key) { return Component.translatable("hud.cdp_killstreak.gunship." + key); }
}
