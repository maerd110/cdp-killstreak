package com.cdp.killstreak;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.Map;

final class MortarEffects {
    private static final double VIEW_RANGE_SQUARED = 150 * 150;

    private MortarEffects() {}

    static void trail(ServerLevel level, StreakService.Match match, Vec3 from, Vec3 to) {
        if (from.distanceToSqr(to) < 1e-8) return;
        var segment = new StreakNetwork.MortarTrail(from, to);
        for (var player : level.players()) {
            if (player.distanceToSqr(to) <= VIEW_RANGE_SQUARED && RewardSounds.inMatch(player, match)) {
                StreakNetwork.sendMortarTrail(player, segment);
            }
        }
    }

    static void airburst(ServerLevel level, StreakService.Match match, Vec3 at) {
        RewardSounds.matchSound(level, match, at, "mortar_airburst", 1.05f, 1.06f + level.random.nextFloat() * .10f);
        for (var player : level.players()) {
            if (player.distanceToSqr(at) > VIEW_RANGE_SQUARED || !RewardSounds.inMatch(player, match)) continue;
            level.sendParticles(player, ParticleTypes.EXPLOSION, true, at.x, at.y, at.z, 2, .30, .18, .30, 0);
            level.sendParticles(player, ParticleTypes.FLASH, true, at.x, at.y, at.z, 1, 0, 0, 0, 0);
            level.sendParticles(player, ParticleTypes.POOF, true, at.x, at.y, at.z, 12, .48, .27, .48, .07);
        }
    }

    static void impact(ServerLevel level, StreakService.Match match, Vec3 at, Map<ServerPlayer, Double> damaged, double lethalRadius) {
        RewardSounds.matchSound(level, match, at, "strike_impact", 1.42f, .94f + level.random.nextFloat() * .12f);
        for (var player : level.players()) {
            Double hitDistanceSquared = damaged.get(player);
            if (hitDistanceSquared == null && (player.distanceToSqr(at) > VIEW_RANGE_SQUARED || !RewardSounds.inMatch(player, match))) continue;
            double distanceSquared = hitDistanceSquared != null ? hitDistanceSquared : player.getBoundingBox().distanceToSqr(at);
            StreakNetwork.sendMortarImpact(player, new StreakNetwork.MortarImpact(at, (float) distanceSquared,
                    hitDistanceSquared != null, (float) lethalRadius));
            level.sendParticles(player, ParticleTypes.EXPLOSION_EMITTER, true, at.x, at.y + .50, at.z, 3, 1.05, .20, 1.05, 0);
            level.sendParticles(player, ParticleTypes.POOF, true, at.x, at.y + .42, at.z, 44, 2.50, .22, 2.50, .13);
            level.sendParticles(player, ParticleTypes.LARGE_SMOKE, true, at.x, at.y + .85, at.z, 32, 1.70, .65, 1.70, .085);
            level.sendParticles(player, ParticleTypes.CAMPFIRE_COSY_SMOKE, true, at.x, at.y + .62, at.z, 12, 1.18, .32, 1.18, .035);
        }
    }
}
