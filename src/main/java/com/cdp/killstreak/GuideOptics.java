package com.cdp.killstreak;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.HitResult;

final class GuideOptics {
    private static final int LIME = 0xFFB5E8CD, AMBER = 0xFFEFC174;

    private GuideOptics() {}

    static void draw(GuiGraphics g, int width, int height, float blend, long remaining) {
        var client = Minecraft.getInstance();
        int x = width / 2, y = height / 2;
        if (blend < .08f) {
            var hold = label("hold", ClientRewardInput.GUIDE_AIM.getTranslatedKeyMessage(), remaining);
            g.fill(x - client.font.width(hold) / 2 - 9, y + 28, x + client.font.width(hold) / 2 + 9, y + 46, 0xAA111C21);
            g.drawCenteredString(client.font, hold, x, y + 33, LIME);
            return;
        }
        int viewHalfHeight = Math.max(27, (int) (height * .34f));
        int viewHalfWidth = Math.min(width / 2 - 14, (int) (viewHalfHeight * 1.36));
        int left = x - viewHalfWidth, right = x + viewHalfWidth, top = y - viewHalfHeight, bottom = y + viewHalfHeight;
        int mask = Math.round(246 * blend) << 24 | 0x080E12;
        int rim = Math.round(180 * blend) << 24 | 0x738B80;
        int tint = Math.round(24 * blend) << 24 | 0x67AB94;
        g.fill(0, 0, width, top, mask);
        g.fill(0, bottom, width, height, mask);
        int corner = Mth.clamp(viewHalfHeight / 5, 8, 25);
        drawLensBand(g, width, left, right, top + corner, bottom - corner, mask, tint, rim);
        for (int row = 0; row < corner; row++) {
            int inset = corner - row;
            drawLensBand(g, width, left + inset, right - inset, top + row, top + row + 1, mask, tint, rim);
            drawLensBand(g, width, left + inset, right - inset, bottom - row - 1, bottom - row, mask, tint, rim);
        }
        g.fill(left + corner, top, right - corner, top + 1, rim);
        g.fill(left + corner, bottom - 1, right - corner, bottom, rim);
        g.enableScissor(left + corner, top + 2, right - corner, bottom - 1);
        SensorMoire.draw(g, left, top, right - left, bottom - top, .72f * blend);
        g.disableScissor();
        var hit = client.player.pick(78, 1, false);
        boolean valid = hit.getType() == HitResult.Type.BLOCK && UavRadarClient.insideMap(hit.getLocation());
        int active = valid ? LIME : AMBER;
        int muted = 0xA292C8AF;
        SensorMotion.draw(g, RemotePhase.GUIDE, client.player.getYRot(), client.player.getXRot(), active, color -> {
            g.fill(x - 27, y, x - 7, y + 1, color);
            g.fill(x + 8, y, x + 28, y + 1, color);
            g.fill(x, y - 23, x + 1, y - 7, color);
            g.fill(x, y + 8, x + 1, y + 24, color);
            g.renderOutline(x - 5, y - 5, 11, 11, color);
        });
        for (int i = 1; i <= 4; i++) {
            int dy = 12 + i * 6;
            g.fill(x - i, y + dy, x + i + 1, y + dy + 1, muted);
        }
        int yaw = Mth.floor(Mth.positiveModulo(client.player.getViewYRot(1) + 180, 360));
        for (int i = -5; i <= 5; i++) {
            int dx = i * 11 - yaw % 5 * 2;
            g.fill(x + dx, top + 17, x + dx + 1, top + (i % 2 == 0 ? 23 : 20), muted);
        }
        g.drawCenteredString(client.font, String.format(java.util.Locale.ROOT, "%03d°", yaw), x, top + 28, LIME);
        int range = Mth.floor(client.player.getEyePosition().distanceTo(hit.getLocation()));
        var distance = label("range", valid ? Integer.toString(range) : "—");
        int readoutY = top + 27;
        int distanceX = left + 13;
        g.fill(distanceX - 4, readoutY - 3, distanceX + client.font.width(distance) + 4, readoutY + 11, 0xC0122024);
        g.drawString(client.font, distance, distanceX, readoutY, active);
        String time = remaining + " s";
        int timerX = right - client.font.width(time) - 13;
        g.fill(timerX - 4, readoutY - 3, right - 9, readoutY + 11, 0xC0122024);
        g.drawString(client.font, time, timerX, readoutY, LIME);
        var prompt = valid ? label("confirm", ClientRewardInput.PRIMARY.getTranslatedKeyMessage()) : label("invalid");
        int promptY = y + Math.min(55, viewHalfHeight - 14), promptHalfWidth = client.font.width(prompt) / 2 + 6;
        g.fill(x - promptHalfWidth, promptY - 3, x + promptHalfWidth + 1, promptY + 11, 0xC0122024);
        g.drawCenteredString(client.font, prompt, x, promptY, active);
    }

    private static void drawLensBand(GuiGraphics g, int width, int left, int right, int top, int bottom,
                                     int mask, int tint, int rim) {
        g.fill(0, top, left, bottom, mask);
        g.fill(right, top, width, bottom, mask);
        g.fill(left, top, right, bottom, tint);
        g.fill(left, top, left + 1, bottom, rim);
        g.fill(right - 1, top, right, bottom, rim);
    }

    private static Component label(String key, Object... args) {
        return Component.translatable("hud.cdp_killstreak.optics." + key, args);
    }
}
