package com.cdp.killstreak;

import net.minecraft.world.phys.Vec3;

/** Fixed Minecraft animation paths, sampled at equal distances so the smoke travels smoothly. */
enum MortarArc {
    STANDARD(90, 54, 29),
    STEEP(28, 93, 45),
    OVERHEAD(.25, 92, 50);

    static final int FLIGHT_TICKS = 60;
    private final double[] horizontal = new double[FLIGHT_TICKS + 1];
    private final double[] height = new double[FLIGHT_TICKS + 1];

    MortarArc(double reach, double startHeight, double arcHeight) {
        double[] length = new double[FLIGHT_TICKS + 1];
        double lastHeight = startHeight;
        for (int i = 1; i <= FLIGHT_TICKS; i++) {
            double t = (double) i / FLIGHT_TICKS;
            double y = heightAt(t, startHeight, arcHeight);
            length[i] = length[i - 1] + Math.hypot(reach / FLIGHT_TICKS, y - lastHeight);
            lastHeight = y;
        }
        int segment = 1;
        for (int tick = 0; tick <= FLIGHT_TICKS; tick++) {
            double distance = length[FLIGHT_TICKS] * ((double) tick / FLIGHT_TICKS);
            while (segment < FLIGHT_TICKS && length[segment] < distance) segment++;
            double fraction = (distance - length[segment - 1]) / (length[segment] - length[segment - 1]);
            double t = (segment - 1 + fraction) / FLIGHT_TICKS;
            horizontal[tick] = reach * (1 - t);
            height[tick] = heightAt(t, startHeight, arcHeight);
        }
    }

    private static double heightAt(double t, double startHeight, double arcHeight) {
        return (1 - t) * (startHeight + 4 * arcHeight * t);
    }

    Vec3 at(Vec3 ground, Vec3 approach, int tick) {
        if (tick > FLIGHT_TICKS) {
            // The aimed block can disappear during flight. Continue until an actual collision.
            Vec3 lastStep = ground.subtract(at(ground, approach, FLIGHT_TICKS - 1));
            return ground.add(lastStep.scale(tick - FLIGHT_TICKS));
        }
        return ground.add(approach.scale(horizontal[tick])).add(0, height[tick], 0);
    }
}
