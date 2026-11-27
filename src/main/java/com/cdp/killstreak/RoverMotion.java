package com.cdp.killstreak;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

final class RoverMotion {
    static final float MODEL_HEIGHT = 1.8f;
    static final double MODEL_UNIT = MODEL_HEIGHT / 34.4;
    static final double GUN_HEIGHT = 29.393 * MODEL_UNIT;
    private static final double TURRET_OFFSET = -1.5779817 * MODEL_UNIT;
    private static final double WHEEL_RADIUS = 6.8379205 * MODEL_UNIT;
    private static final double HALF_TRACK = 10.0990826 * MODEL_UNIT;
    static final double OPTIC_HEIGHT = 2.25;
    private static final double OPTIC_SETBACK = 1.80;

    static final double MUZZLE_DISTANCE = 13.643 * MODEL_UNIT;
    static final double SIGHT_DISTANCE = 96;
    private static final float TURRET_YAW_PER_TICK = 120f / 20;
    private static final float TURRET_PITCH_PER_TICK = 90f / 20;

    private RoverMotion() {}

    static Vec3 opticPosition(Entity rover, Vec3 base, float yaw) {
        Vec3 pivot = base.add(0, GUN_HEIGHT, 0);
        Vec3 intended = base.add(Vec3.directionFromRotation(0, yaw).scale(-OPTIC_SETBACK)).add(0, OPTIC_HEIGHT, 0);
        var obstruction = rover.level().clip(new ClipContext(pivot, intended, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, rover));
        return obstruction.getType() == HitResult.Type.BLOCK
                ? obstruction.getLocation().add(pivot.subtract(intended).normalize().scale(.035)) : intended;
    }

    static Vec3 gunPosition(Vec3 base, float hullYaw, float turretYaw) {
        return base.add(Vec3.directionFromRotation(0, hullYaw).scale(TURRET_OFFSET))
                .subtract(Vec3.directionFromRotation(0, turretYaw).scale(TURRET_OFFSET)).add(0, GUN_HEIGHT, 0);
    }

    static Vec3 desiredGunDirection(BombDrone rover, float viewYaw, float viewPitch) {
        Vec3 optic = opticPosition(rover, rover.position(), viewYaw);
        Vec3 sight = Vec3.directionFromRotation(viewPitch, viewYaw);
        Vec3 end = optic.add(sight.scale(SIGHT_DISTANCE));
        var terrain = new AircraftWeapons.LoadedTerrain((ServerLevel) rover.level());
        var hit = terrain.clip(new ClipContext(optic, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, rover));
        Vec3 gun = gunPosition(rover.position(), rover.getYRot(), rover.turretYaw());
        Vec3 target = hit.getType() == HitResult.Type.BLOCK ? hit.getLocation() : end;
        // A surface behind the muzzle may be visible to the optic. Keep the barrel facing forward.
        Vec3 aim = target.subtract(gun);
        return aim.dot(sight) > MUZZLE_DISTANCE + .02 ? aim.normalize() : sight;
    }

    static float traverseYaw(float current, float target) {
        return Mth.wrapDegrees(Mth.approachDegrees(current, target, TURRET_YAW_PER_TICK));
    }

    static float traversePitch(float current, float target) {
        return Mth.approach(current, Mth.clamp(target, -90f, 90f), TURRET_PITCH_PER_TICK);
    }

    static float steer(float yaw, StreakNetwork.PilotInput input) {
        return Mth.wrapDegrees(yaw + input.axis(3, 2) * 6.25f);
    }

    static DroneMotion.Step step(BombDrone rover, Vec3 position, Vec3 velocity, float hullYaw,
                                 StreakNetwork.PilotInput input, AABB bounds, Vec3 owner, int range) {
        Vec3 forward = Vec3.directionFromRotation(0, hullYaw);
        Vec3 horizontal = accelerate(forward.scale(velocity.dot(forward)), forward.scale(input.axis(0, 1)));
        Vec3 requested = horizontal.add(0, Math.max(-.9, velocity.y - .08), 0);
        AABB box = rover.getBoundingBox().move(position.subtract(rover.position()));
        Vec3 allowed = collide(rover, box, requested);

        // Allow a grounded chassis to climb stairs and slabs while keeping wall collision.
        if (allowed.horizontalDistanceSqr() + 1e-6 < horizontal.lengthSqr() && allowed.y > requested.y) {
            Vec3 lift = collide(rover, box, new Vec3(0, .62, 0));
            Vec3 raisedMotion = collide(rover, box.move(lift), horizontal);
            if (raisedMotion.horizontalDistanceSqr() > allowed.horizontalDistanceSqr() + 1e-6) {
                Vec3 drop = collide(rover, box.move(lift.add(raisedMotion)), new Vec3(0, -.64, 0));
                allowed = lift.add(raisedMotion).add(drop);
            }
        }

        Vec3 next = position.add(allowed);
        if (!bounds.contains(next) || next.distanceToSqr(owner) > range * range
                || !rover.level().hasChunkAt(BlockPos.containing(next))) return new DroneMotion.Step(position, Vec3.ZERO);
        return new DroneMotion.Step(next, new Vec3(allowed.x, Math.min(0, allowed.y), allowed.z));
    }

    static final class Wheels {
        private float left, right, previousLeft, previousRight;
        private Vec3 position;
        private float yaw;

        void reset(Vec3 position, float yaw, Wheels current) {
            this.position = position;
            this.yaw = yaw;
            previousLeft = left = current.angle(1, 1);
            previousRight = right = current.angle(-1, 1);
        }

        void move(Vec3 next, float heading) {
            previousLeft = left;
            previousRight = right;
            if (position != null && position.distanceToSqr(next) < 4) {
                float turn = Mth.wrapDegrees(heading - yaw);
                double forward = next.subtract(position).dot(Vec3.directionFromRotation(0, yaw + turn / 2));
                double differential = turn * Mth.DEG_TO_RAD * HALF_TRACK;
                left = Mth.wrapDegrees(left + (float) Math.toDegrees((forward + differential) / WHEEL_RADIUS));
                right = Mth.wrapDegrees(right + (float) Math.toDegrees((forward - differential) / WHEEL_RADIUS));
            }
            position = next;
            yaw = heading;
        }

        float angle(float axleX, float partial) {
            return axleX > 0 ? Mth.rotLerp(partial, previousLeft, left) : Mth.rotLerp(partial, previousRight, right);
        }
    }

    static Vec3 accelerate(Vec3 current, Vec3 steering) {
        if (steering.lengthSqr() < 1e-6) {
            return current.lengthSqr() < .0001 ? Vec3.ZERO : current.scale(.82);
        }
        double forwardSpeed = current.dot(steering);
        double traction = Mth.clamp(forwardSpeed / .13, 0, 1);
        double limit = forwardSpeed < -.015 ? .064 : .016 + .041 * traction;
        // Retain lateral momentum when the steering direction changes.
        Vec3 requested = steering.scale(.31).subtract(current);
        return current.add(requested.lengthSqr() > limit * limit ? requested.normalize().scale(limit) : requested);
    }

    private static Vec3 collide(BombDrone rover, AABB box, Vec3 motion) {
        var level = rover.level();
        return Entity.collideBoundingBox(rover, motion, box, level, level.getEntityCollisions(rover, box.expandTowards(motion)));
    }
}
