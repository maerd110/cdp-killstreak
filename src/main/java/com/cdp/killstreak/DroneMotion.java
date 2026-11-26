package com.cdp.killstreak;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class DroneMotion {
    private static final double SPEED = 0.62;

    private DroneMotion() {}

    record Step(Vec3 position, Vec3 velocity) {}

    static Step step(BombDrone drone, Vec3 position, Vec3 velocity, StreakNetwork.PilotInput input, AABB bounds, Vec3 owner, int range) {
        Vec3 forward = Vec3.directionFromRotation(input.pitch(), input.yaw());
        Vec3 right = Vec3.directionFromRotation(0, input.yaw() + 90);
        Vec3 direction = forward.scale(input.axis(0, 1)).add(right.scale(input.axis(3, 2)))
                .add(0, input.axis(4, 5), 0);
        Vec3 motion = accelerate(velocity, direction);
        if (motion.lengthSqr() == 0) return new Step(position, Vec3.ZERO);
        Vec3 next = position.add(motion);
        var level = drone.level();
        if (!bounds.contains(next) || next.distanceToSqr(owner) > range * range || !level.hasChunkAt(BlockPos.containing(next))) {
            return new Step(position, Vec3.ZERO);
        }
        AABB box = drone.getBoundingBox().move(position.subtract(drone.position()));
        Vec3 allowed = Entity.collideBoundingBox(drone, motion, box, level, level.getEntityCollisions(drone, box.expandTowards(motion)));
        return new Step(position.add(allowed), allowed);
    }

    static Vec3 accelerate(Vec3 velocity, Vec3 direction) {
        if (direction.lengthSqr() > 1) direction = direction.normalize();
        Vec3 motion = direction.lengthSqr() == 0 ? velocity.scale(0.72) : velocity.lerp(direction.scale(SPEED), 0.32);
        return motion.lengthSqr() < 0.0001 ? Vec3.ZERO : motion;
    }
}
