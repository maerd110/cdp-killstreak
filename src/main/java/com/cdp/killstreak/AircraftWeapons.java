package com.cdp.killstreak;

import com.cdp.killstreak.mixin.TaczBulletAccess;
import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.entity.EntityKineticBullet;
import com.tacz.guns.init.ModEntities;
import com.tacz.guns.util.ExplodeUtil;
import com.tacz.guns.util.HitboxHelper;
import com.tacz.guns.util.block.BlockRayTrace;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

final class AircraftWeapons {
    static final String REWARD_ROUND = "cdp_killstreak.round";
    static final ResourceLocation GUNSHIP_ROUND_AMMO = KillstreakMod.id("gunship_round");
    static final ResourceLocation GUNSHIP_SHELL_AMMO = KillstreakMod.id("gunship_shell");
    static final int HELICOPTER = -2;
    static final ResourceLocation MACHINE_GUN_DISPLAY = new ResourceLocation("tacz", "m4a1");
    private static final List<Round> GUNSHIP_ROUNDS = new ArrayList<>();

    private AircraftWeapons() {}

    static boolean fire(ServerPlayer owner, StreakService.Match match, Entity platform, Vec3 muzzle, Vec3 direction,
                        int weapon, float damage, float radius) {
        var shot = new Round(owner, match, platform, muzzle, weapon, damage, radius);
        float speed = switch (weapon) { case HELICOPTER, 1 -> 18; case 2 -> 13; case -1 -> 9; default -> 26; };
        shot.shoot(direction.x, direction.y, direction.z, speed, 0);
        if (!owner.serverLevel().addFreshEntity(shot)) return false;
        if (weapon >= 0) {
            shot.flightPosition = muzzle;
            shot.flightVelocity = shot.getDeltaMovement();
            GUNSHIP_ROUNDS.add(shot);
        }
        emitMuzzle(owner, match, platform, muzzle, muzzle.add(direction), weapon);
        return true;
    }

    static void tickGunshipRounds(MinecraftServer server) {
        GUNSHIP_ROUNDS.removeIf(round -> round.level.getServer() == server && !round.advanceGunship());
    }

    static void clearGunshipRounds() {
        GUNSHIP_ROUNDS.clear();
    }

    private static void emitMuzzle(ServerPlayer owner, StreakService.Match match, Entity platform, Vec3 muzzle, Vec3 aim, int weapon) {
        var level = owner.serverLevel();
        if (weapon == HELICOPTER) {
            StreakNetwork.helicopterShot(platform, new StreakNetwork.ShotFx(platform.getId(), weapon, muzzle, aim, false, false, false));
            RewardSounds.vehicleReport(level, owner, muzzle, "helicopter_fire", 1.38f, .79f + level.random.nextFloat() * .09f);
            return;
        }
        if (!(platform instanceof BombDrone drone && drone.rover())) {
            level.sendParticles(ParticleTypes.FLAME, muzzle.x, muzzle.y, muzzle.z, weapon == 2 ? 9 : 4, .08, .08, .08, .035);
            level.sendParticles(ParticleTypes.POOF, muzzle.x, muzzle.y, muzzle.z, weapon == 2 ? 9 : 2, .11, .11, .11, .03);
        }
        level.broadcastEntityEvent(platform, (byte) (90 + weapon + 1));
        RewardSounds.fire(owner, muzzle, weapon);
        StreakNetwork.shotFx(owner, new StreakNetwork.ShotFx(platform.getId(), weapon, muzzle, aim, false, false, false));
    }

    private static final class Round extends EntityKineticBullet {
        private final ServerLevel level;
        private ServerPlayer pilot;
        private final StreakService.Match match;
        private final Entity platform;
        private final AABB area;
        private final int weapon;
        private final float damage, radius;
        private Vec3 flightPosition, flightVelocity;
        private int remainingFlight = 160;

        Round(ServerPlayer pilot, StreakService.Match match, Entity platform, Vec3 origin, int weapon, float damage,
              float radius) {
            super(ModEntities.BULLET.get(), pilot.serverLevel());
            level = pilot.serverLevel();
            this.pilot = pilot;
            this.match = match;
            this.platform = platform;
            this.weapon = weapon;
            this.damage = damage;
            this.radius = radius;
            area = match.room().mapArea().getBlockInclusiveAABB();
            setOwner(pilot);
            setPos(origin);
            getPersistentData().putBoolean(REWARD_ROUND, true);
            TaczBulletAccess nativeBullet = (TaczBulletAccess) (EntityKineticBullet) this;
            nativeBullet.killstreak$setAmmo(switch (weapon) {
                case 0 -> GUNSHIP_ROUND_AMMO;
                case 1, 2 -> GUNSHIP_SHELL_AMMO;
                default -> new ResourceLocation("tacz", "556x45");
            });
            var gun = weapon >= 1 ? new ResourceLocation("tacz", "rpg7") : MACHINE_GUN_DISPLAY;
            nativeBullet.killstreak$setGun(gun);
            nativeBullet.killstreak$setDisplay(DefaultAssets.DEFAULT_GUN_DISPLAY_ID);
            nativeBullet.killstreak$setTracer(weapon < 0);
            nativeBullet.killstreak$setFriction(0);
            nativeBullet.killstreak$setLife(Integer.MAX_VALUE);
        }

        @Override public boolean shouldBeSaved() { return false; }

        @Override protected void onBulletTick() {
            if (weapon >= 0) return;
            Vec3 from = position(), movement = getDeltaMovement();
            if (!canTravel(from) || movement.lengthSqr() < 1e-6) {
                discard();
                return;
            }
            Vec3 to = from.add(movement);
            Vec3 loadedEnd = loadedEnd(from, to, movement);
            if (loadedEnd.equals(from)) {
                discard();
                return;
            }
            // TaCZ advances and renders the entity. Filter candidates before resolving this tick's collision.
            // Its regular projectile logic calls onHitBlock even when the trace reports MISS.
            var block = BlockRayTrace.rayTraceBlocks(level, new ClipContext(from, loadedEnd, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, this));
            if (!hit(from, loadedEnd, block) && loadedEnd != to) discard();
        }

        private boolean canTravel(Vec3 from) {
            if (from.y < level.getMinBuildHeight() - 16
                    || !level.getWorldBorder().isWithinBounds(BlockPos.containing(from))) return false;
            var owner = SupportService.activeOwner(pilot, match, level);
            if (owner == null) return false;
            if (pilot != owner) {
                pilot = owner;
                setOwner(owner);
            }
            return true;
        }

        private boolean advanceGunship() {
            if (remainingFlight-- <= 0 || !canTravel(flightPosition)) {
                discard();
                return false;
            }
            Vec3 from = flightPosition;
            flightPosition = from.add(flightVelocity);
            // Resolve the shot on the match tick even if the tracer crosses a non-ticking chunk.
            var block = new LoadedTerrain(level).clip(new ClipContext(from, flightPosition, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, this));
            return !hit(from, flightPosition, block);
        }

        private boolean hit(Vec3 from, Vec3 end, BlockHitResult block) {
            boolean hitBlock = block.getType() == HitResult.Type.BLOCK;
            Vec3 limit = hitBlock ? block.getLocation() : end;
            ServerPlayer victim = null;
            Vec3 contact = null;
            double nearest = from.distanceToSqr(limit);
            for (var candidate : level.getEntitiesOfClass(ServerPlayer.class, new AABB(from, limit).inflate(1),
                    player -> SupportService.enemy(player, match, area))) {
                var bounds = HitboxHelper.getFixedBoundingBox(candidate, pilot);
                Vec3 at = bounds.contains(from) ? from : bounds.clip(from, limit).orElse(null);
                if (at != null && from.distanceToSqr(at) < nearest) {
                    nearest = from.distanceToSqr(at);
                    contact = at;
                    victim = candidate;
                }
            }
            if (victim != null) {
                if (radius == 0 && damage > 0) {
                    var source = SupportService.usesVehicleDamageSource(pilot, match)
                            ? level.damageSources().mobProjectile(platform, null)
                            : level.damageSources().mobProjectile(this, pilot);
                    victim.hurt(source, damage);
                }
                impact(contact, true);
            } else if (hitBlock) {
                impact(limit.add(Vec3.atLowerCornerOf(block.getDirection().getNormal()).scale(.055)), false);
            }
            return victim != null || hitBlock;
        }

        private Vec3 loadedEnd(Vec3 from, Vec3 to, Vec3 movement) {
            var missing = BlockGetter.traverseBlocks(new Vec3(from.x / 16, .5, from.z / 16),
                    new Vec3(to.x / 16, .5, to.z / 16), level,
                    (world, chunk) -> world.getChunkSource().getChunkNow(chunk.getX(), chunk.getZ()) == null
                            ? chunk.immutable() : null, world -> null);
            if (missing == null) return to;
            double entry = Math.max(chunkEntry(from.x, movement.x, missing.getX()),
                    chunkEntry(from.z, movement.z, missing.getZ()));
            return from.add(movement.scale(Math.max(0, entry - 1e-4)));
        }

        private static double chunkEntry(double origin, double movement, int chunk) {
            if (movement == 0) return Double.NEGATIVE_INFINITY;
            return (16.0 * (movement > 0 ? chunk : chunk + 1) - origin) / movement;
        }

        private void impact(Vec3 at, boolean target) {
            if (radius > 0 && area.inflate(.4).contains(at)) {
                var source = SupportService.usesVehicleDamageSource(pilot, match) ? platform : this;
                SupportService.blastDamage(pilot, match, source, at, radius, damage);
            }
            boolean explosive = weapon >= 1 || radius > 0;
            var effect = new StreakNetwork.ShotFx(platform.getId(), weapon, at, at, true, target, explosive);
            if (weapon >= 0) {
                gunshipImpact(effect);
                discard();
                return;
            }
            if (explosive) {
                ExplodeUtil.createExplosion(pilot, this, 0, Math.max(radius, 2.3f), false, false, at);
                RewardSounds.impact(level, at, weapon);
            } else {
                level.sendParticles(ParticleTypes.CRIT, at.x, at.y, at.z, 7, .15, .14, .15, .08);
            }
            if (weapon != HELICOPTER) StreakNetwork.shotFx(pilot, effect);
            discard();
        }

        private void gunshipImpact(StreakNetwork.ShotFx effect) {
            Vec3 at = effect.origin();
            for (var listener : level.players()) {
                if (listener != pilot && (listener.distanceToSqr(at) > 150 * 150 || !RewardSounds.inMatch(listener, match))) continue;
                StreakNetwork.shotFx(listener, effect);
            }
            if (effect.explosive()) {
                level.playSound(pilot, at.x, at.y, at.z, RewardSounds.event(weapon == 2 ? "impact_heavy" : "impact_medium"),
                        net.minecraft.sounds.SoundSource.PLAYERS, 1.15f, 1f);
            }
        }
    }

    record LoadedTerrain(ServerLevel level, double ceiling) implements BlockGetter {
        LoadedTerrain(ServerLevel level) { this(level, level.getMaxBuildHeight()); }

        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public BlockState getBlockState(BlockPos pos) {
            if (pos.getY() >= ceiling) return Blocks.AIR.defaultBlockState();
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            return chunk == null ? Blocks.AIR.defaultBlockState() : chunk.getBlockState(pos);
        }
        @Override public FluidState getFluidState(BlockPos pos) { return Fluids.EMPTY.defaultFluidState(); }
        @Override public int getHeight() { return level.getHeight(); }
        @Override public int getMinBuildHeight() { return level.getMinBuildHeight(); }
    }
}
