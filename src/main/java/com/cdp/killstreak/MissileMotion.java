package com.cdp.killstreak;

import net.minecraft.util.Mth;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

final class MissileMotion {
    static final float START_PITCH = 86;

    private MissileMotion() {}

    static float pitch(float pitch) { return Mth.clamp(pitch, 30, 89); }

    static float cameraPitch(float pitch, RemotePhase phase) {
        return phase.movingMissile() ? pitch(pitch) : Mth.clamp(pitch, 55, 89);
    }

    static float speed(float speed, RemotePhase phase) {
        return switch (phase) {
            case DIVING -> Math.min(1.32f, speed + 0.24f);
            case BOOSTED -> Math.min(2.72f, speed + 0.42f);
            default -> 0;
        };
    }

    static Vec3 destination(Vec3 position, StreakNetwork.PilotInput input, float speed) {
        return position.add(Vec3.directionFromRotation(pitch(input.pitch()), input.yaw()).scale(speed));
    }

    static Vec3 cruiseVelocity(float yaw) { return Vec3.directionFromRotation(0, yaw).scale(0.10); }

    static Vec3 cruise(AirToGroundMissile missile, Vec3 from, Vec3 velocity, AABB limits) {
        Vec3 to = from.add(velocity);
        if (to.x < limits.minX || to.x >= limits.maxX || to.z < limits.minZ || to.z >= limits.maxZ
                || !missile.level().hasChunkAt(BlockPos.containing(to))) return from;
        return blockHit(missile, from, to).getType() == HitResult.Type.MISS ? to : from;
    }

    static BlockHitResult blockHit(AirToGroundMissile missile, Vec3 from, Vec3 to) {
        return missile.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, missile));
    }
}
