package com.cdp.killstreak;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class RoverAutopilot {
    private static final double SEARCH_RANGE = 36;
    private static final double HOLD_RANGE = 9;

    private ServerPlayer target;
    private Vec3 shotOffset;
    private Path route;
    private int nextPlan;

    record Drive(StreakNetwork.PilotInput input, ServerPlayer target) {}

    Drive drive(BombDrone rover, ServerPlayer owner, StreakService.Match match, AABB bounds, int range, int now) {
        var level = owner.serverLevel();
        Vec3 feet = rover.position();
        Vec3 gun = RoverMotion.gunPosition(feet, rover.getYRot(), rover.turretYaw());
        var previousTarget = target;
        if (!eligible(target, match, bounds, rover, owner, range)) {
            if (target != null) nextPlan = 0;
            target = null;
        }
        if (now >= nextPlan) {
            selectRoute(rover, owner, match, bounds, range, level);
            nextPlan = now + (target == null ? 14 : 8);
        }
        if (target != previousTarget) shotOffset = null;

        boolean visible = target != null && SupportService.clearShot(level, rover, gun, target.getBoundingBox().getCenter());
        Vec3 aim = visible ? target.getBoundingBox().getCenter().subtract(gun) : Vec3.ZERO;
        Vec3 waypoint = waypoint(rover, feet);
        boolean hold = visible && aim.horizontalDistanceSqr() <= HOLD_RANGE * HOLD_RANGE;
        Vec3 travel = hold ? Vec3.ZERO : waypoint != null ? waypoint.subtract(feet)
                : visible ? aim : Vec3.ZERO;
        float travelYaw = travel.horizontalDistanceSqr() < .001 ? rover.turretYaw()
                : (float) Math.toDegrees(Math.atan2(-travel.x, travel.z));
        float turn = travel.horizontalDistanceSqr() < .001 ? 0
                : Mth.wrapDegrees(travelYaw - rover.getYRot());
        int buttons = (travel.horizontalDistanceSqr() > .001 && Math.abs(turn) < 62 ? 1 : 0)
                | (turn > 3.1f ? 8 : turn < -3.1f ? 4 : 0);
        return new Drive(new StreakNetwork.PilotInput(0, buttons, travelYaw, 0), visible ? target : null);
    }

    boolean aim(BombDrone rover, Drive drive) {
        if (drive.target() == null) {
            rover.turnTurretToward(Vec3.directionFromRotation(0, drive.input().yaw()), drive.input().yaw());
            return false;
        }
        var gun = RoverMotion.gunPosition(rover.position(), rover.getYRot(), rover.turretYaw());
        var bounds = drive.target().getBoundingBox();
        // Keep one aim point per shot so misses also follow the visible barrel.
        if (shotOffset == null) shotOffset = HindRig.aimOffset(gun, bounds, rover.getRandom());
        Vec3 aim = bounds.getCenter().add(shotOffset).subtract(gun);
        return rover.turnTurretToward(aim, rover.turretYaw())
                && SupportService.clearShot((ServerLevel) rover.level(), rover, gun, bounds.getCenter());
    }

    void shotFired() { shotOffset = null; }

    private void selectRoute(BombDrone rover, ServerPlayer owner, StreakService.Match match, AABB bounds,
                             int range, ServerLevel level) {
        target = level.players().stream().filter(player -> eligible(player, match, bounds, rover, owner, range))
                .min(java.util.Comparator.comparingDouble(player -> player.distanceToSqr(rover))).orElse(null);
        if (target != null) {
            var candidate = rover.getNavigation().createPath(target.blockPosition(), 1);
            var gun = rover.position().add(0, RoverMotion.GUN_HEIGHT, 0);
            if (candidate != null && candidate.getNodeCount() > 1
                    || SupportService.clearShot(level, rover, gun, target.getBoundingBox().getCenter())) {
                route = candidate;
                return;
            }
            target = null;
        }
        if (route == null || route.isDone()) {
            Vec3 from = rover.position();
            for (int attempt = 0; attempt < 5; attempt++) {
                var angle = level.random.nextDouble() * Math.PI * 2;
                var goal = from.add(Math.cos(angle) * 11, 0, Math.sin(angle) * 11);
                if (!bounds.contains(goal) || !level.hasChunkAt(BlockPos.containing(goal))
                        || goal.distanceToSqr(owner.position()) > range * range) continue;
                var candidate = rover.getNavigation().createPath(BlockPos.containing(goal), 1);
                if (candidate != null && candidate.getNodeCount() > 1) {
                    route = candidate;
                    break;
                }
            }
        }
    }

    private Vec3 waypoint(BombDrone rover, Vec3 feet) {
        if (route == null) return null;
        while (!route.isDone()) {
            Vec3 point = route.getNextEntityPos(rover);
            if (point.subtract(feet).horizontalDistanceSqr() > .64 || Math.abs(point.y - feet.y) > 1) return point;
            route.advance();
        }
        return null;
    }

    private static boolean eligible(ServerPlayer candidate, StreakService.Match match, AABB bounds,
                                    BombDrone rover, ServerPlayer owner, int range) {
        return SupportService.enemy(candidate, match, bounds) && candidate.level() == rover.level()
                && candidate.distanceToSqr(rover) <= SEARCH_RANGE * SEARCH_RANGE
                && candidate.distanceToSqr(owner) <= range * range;
    }
}
