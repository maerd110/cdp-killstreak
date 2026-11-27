package com.cdp.killstreak;

import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class HindRig {
    static final double HEIGHT_OFFSET = .27;
    // The muzzle sits below the imported nose, ahead of the chin fairing.
    private static final double SCALE = .0185;
    private static final Vec3 MUZZLE = new Vec3(0, HEIGHT_OFFSET + (21 - 18) * SCALE, (-137 - 18) * SCALE);

    private HindRig() {}

    static Vec3 muzzleOffset(float yaw) {
        return MUZZLE.yRot((180 - yaw) * Mth.DEG_TO_RAD);
    }

    static Vec3 aim(Vec3 muzzle, AABB target, RandomSource random) {
        return target.getCenter().add(aimOffset(muzzle, target, random)).subtract(muzzle).normalize();
    }

    static Vec3 aimOffset(Vec3 muzzle, AABB target, RandomSource random) {
        if (random.nextFloat() < .90f) return Vec3.ZERO;
        Vec3 path = target.getCenter().subtract(muzzle);
        Vec3 sideways = path.horizontalDistanceSqr() < 1e-6 ? new Vec3(1, 0, 0)
                : new Vec3(path.z, 0, -path.x).normalize();
        double miss = Math.max(.8, Math.max(target.getXsize(), target.getZsize()) * 1.25);
        return sideways.scale(random.nextBoolean() ? miss : -miss);
    }
}
