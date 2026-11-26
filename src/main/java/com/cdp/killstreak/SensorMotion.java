package com.cdp.killstreak;

import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

final class SensorMotion {
    private static RemotePhase previousMode = RemotePhase.NONE;
    private static long sampledAt;
    private static float previousYaw, previousPitch, horizontal, vertical;

    @FunctionalInterface
    interface Reticle { void draw(int color); }

    private SensorMotion() {}

    static void draw(GuiGraphics g, RemotePhase mode, float yaw, float pitch, int color, Reticle reticle) {
        long now = Util.getNanos();
        float elapsed = (now - sampledAt) * 1e-9f;
        if (mode != previousMode || elapsed > .15f) {
            horizontal = vertical = 0;
        } else {
            float response = (float) -Math.expm1(-elapsed / .024);
            float gain = .034f / Math.max(.005f, elapsed);
            horizontal = Mth.lerp(response, horizontal, Mth.clamp(Mth.wrapDegrees(yaw - previousYaw) * gain, -4.2f, 4.2f));
            vertical = Mth.lerp(response, vertical, Mth.clamp((pitch - previousPitch) * gain, -3.5f, 3.5f));
        }
        previousMode = mode;
        sampledAt = now;
        previousYaw = yaw;
        previousPitch = pitch;
        float amount = Math.max(Math.abs(horizontal), Math.abs(vertical));
        if (amount > .55f) {
            float strength = Mth.clamp((amount - .55f) / 2.4f, 0, 1);
            for (int tap = 3; tap >= 1; tap--) {
                float distance = tap / 3f;
                int alpha = Math.round((18 - tap * 3) * strength);
                if (alpha == 0) continue;
                g.pose().pushPose();
                g.pose().translate(-horizontal * distance, -vertical * distance, 0);
                reticle.draw(alpha << 24 | (color & 0xFFFFFF));
                g.pose().popPose();
            }
        }
        reticle.draw(color);
    }
}
