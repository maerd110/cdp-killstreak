package com.cdp.killstreak;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

final class GunshipFlyby {
    private static final double FORWARD_SPEED = 12.27 / 71;
    // Model-space locations run from behind the tail, down around it, and forward along the port hull.
    // The port leg stays above the gun barrels, drawing closer to the hull at the inner propeller.
    private static final Vec3[] TRACK = {
            new Vec3(-.12, -.3375, 7.209),
            new Vec3(-.25, -.22, 6.85),
            new Vec3(-.40, -.06, 6.15),
            new Vec3(-.64, .075, 4.55),
            new Vec3(-.83, .105, 3.15),
            new Vec3(-.90, .11, 2.25),
            new Vec3(-.88, .085, 1.44),
            new Vec3(-.86, .065, .80),
            new Vec3(-.83, .047, .04),
            new Vec3(-.76, .005, -.60),
            new Vec3(-.665, -.018, -1.15),
            new Vec3(-.656, -.028, -1.27),
            new Vec3(-.651, -.073, -1.46),
            new Vec3(-.650, -.071, -1.65),
            new Vec3(-.725, .040, -1.82),
            new Vec3(-.82, .10, -2.30),
            new Vec3(-.85, .11, -2.90),
            new Vec3(-.78, .12, -3.60),
            new Vec3(-.63, .12, -4.22)
    };
    private static final Vec3[] TANGENTS = new Vec3[TRACK.length];
    private static final Vec3[] CURVATURES = new Vec3[TRACK.length];

    static {
        int last = TRACK.length - 1;
        for (int i = 0; i <= last; i++) {
            Vec3 point = TRACK[i], before = TRACK[Math.max(0, i - 1)], after = TRACK[Math.min(last, i + 1)];
            double span = after.z - before.z;
            TANGENTS[i] = after.subtract(before).scale(1 / span);
            CURVATURES[i] = i == 0 || i == last ? Vec3.ZERO : after.subtract(point).scale(1 / (after.z - point.z))
                    .subtract(point.subtract(before).scale(1 / (point.z - before.z))).scale(2 / span);
        }
    }

    private GunshipFlyby() {}

    static float railProgress(float exteriorProgress) {
        float elapsed = Math.max(0, exteriorProgress * StreakService.GUNSHIP_FLYBY_TICKS - StreakService.GUNSHIP_TAIL_TICKS);
        float ramp = 26;
        float u = elapsed / ramp;
        // Integrate a smooth change of speed so the follow shot and the rail share zero velocity at the join.
        float distance = u < 1 ? ramp * u * u * u * (1 - .5f * u) : elapsed - ramp / 2;
        return (float) Mth.clamp(distance * FORWARD_SPEED / (TRACK[0].z - TRACK[TRACK.length - 1].z), 0, 1);
    }

    static float tailSway(float elapsed) {
        return 1 - DroneCamera.ease((elapsed - 17) / 16);
    }

    static Vec3 cameraPosition(float exteriorProgress) {
        float elapsed = exteriorProgress * StreakService.GUNSHIP_FLYBY_TICKS;
        float sway = tailSway(elapsed);
        return position(railProgress(exteriorProgress)).add(sway * .062 * Mth.sin(elapsed * .105f),
                sway * .034 * Mth.sin(elapsed * .089f), 0);
    }

    static float wingPass(float progress) {
        return DroneCamera.ease((progress - .58f) / .13f) * (1 - DroneCamera.ease((progress - .80f) / .12f));
    }

    static float wingRoll(float progress) {
        return wingPass(progress) * .92f * Mth.sin((progress - .66f) * 13f);
    }

    static float aircraftRoll(float age) { return .68f * Mth.sin(age * .082f); }
    static float aircraftPitch(float age) { return .37f * Mth.sin(age * .069f + .7f); }
    static float aircraftLift(float age) { return .045f * Mth.sin(age * .074f); }

    static Vec3 position(float progress) {
        int last = TRACK.length - 1;
        float time = Mth.clamp(progress, 0, 1);
        double z = Mth.lerp(time, TRACK[0].z, TRACK[last].z);
        int index = 0;
        while (index < last - 1 && z < TRACK[index + 1].z) index++;
        Vec3 start = TRACK[index], end = TRACK[index + 1];
        double span = end.z - start.z;
        double t = (z - start.z) / span;
        double u = 1 - t, t2 = t * t, u2 = u * u;
        // Shared derivatives keep velocity and acceleration continuous where the path changes direction.
        Vec3 position = start.lerp(end, t2 * t * (t * (6 * t - 15) + 10))
                .add(TANGENTS[index].scale(span * t * u2 * u * (1 + 3 * t)))
                .add(TANGENTS[index + 1].scale(-span * t2 * t * u * (1 + 3 * u)))
                .add(CURVATURES[index].scale(.5 * span * span * t2 * u2 * u))
                .add(CURVATURES[index + 1].scale(.5 * span * span * t2 * t * u2));
        double rise = Math.sin(Math.PI * time);
        double drift = .026 * rise * rise * Math.sin(2 * Math.PI * time);
        return new Vec3(position.x, position.y + drift, z);
    }
}
