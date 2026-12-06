package com.cdp.killstreak;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleSupplier;

final class SupportService {
    private static final List<Barrage> BARRAGES = new ArrayList<>();
    private static final List<Helicopter> HELICOPTERS = new ArrayList<>();
    private static final int HELICOPTER_HOLD_TICKS = 120;
    private static final int HELICOPTER_FIRE_INTERVAL = 4;
    private static final double HELICOPTER_RELOCATE_RADIUS = 64;
    private static final double HELICOPTER_TARGET_RADIUS = 80;

    enum Cannon {
        LIGHT(150, 2, 12, KillstreakConfig.CANNON_25_DAMAGE::get, KillstreakConfig.CANNON_25_RADIUS::get),
        MEDIUM(24, 9, 20, KillstreakConfig.CANNON_40_DAMAGE::get, KillstreakConfig.CANNON_40_RADIUS::get),
        HEAVY(5, 42, 42, KillstreakConfig.CANNON_105_DAMAGE::get, KillstreakConfig.CANNON_105_RADIUS::get);

        final int capacity, interval, reload;
        final DoubleSupplier damage, radius;

        Cannon(int capacity, int interval, int reload, DoubleSupplier damage, DoubleSupplier radius) {
            this.capacity = capacity;
            this.interval = interval;
            this.reload = reload;
            this.damage = damage;
            this.radius = radius;
        }
    }

    record Orbit(Vec3 center, double radius, double speed, int start) {
        Vec3 position(int now) {
            double angle = (now - start) * speed;
            return center.add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
        }
    }

    static final class BarrageMarker extends Marker {
        BarrageMarker(ServerLevel level) { super(EntityType.MARKER, level); }
    }

    private static final class Barrage {
        private static final int SHELL_COUNT = 12;
        private static final int START_DELAY = 100;
        private static final int REPORT_LEAD_TICKS = 80;
        private static final int SCATTER_RADIUS = 20;
        private static final double AIRBURST_HEIGHT = 7;
        private static final List<MortarArc> APPROACH_ARCS = List.of(MortarArc.STANDARD, MortarArc.STEEP);

        final ServerPlayer owner;
        final StreakService.Match match;
        final ServerLevel level;
        final BarrageMarker source;
        final Vec3 target, approach;
        final AABB area;
        final AircraftWeapons.LoadedTerrain terrain;
        final double radius = KillstreakConfig.MORTAR_RADIUS.get();
        final double lethalRadius = KillstreakConfig.MORTAR_LETHAL_RADIUS.get();
        final float damage = KillstreakConfig.MORTAR_DAMAGE.get().floatValue();
        final List<Shell> shells = new ArrayList<>();
        int remaining = SHELL_COUNT;
        int nextReport;

        Barrage(ServerPlayer owner, StreakService.Match match, BlockHitResult hit) {
            this.owner = owner;
            this.match = match;
            level = owner.serverLevel();
            area = match.room().mapArea().getBlockInclusiveAABB();
            terrain = new AircraftWeapons.LoadedTerrain(level, Math.min(area.maxY, level.getMaxBuildHeight()));
            // Keep the fallback column inside the designated block even when aiming at its side.
            target = hit.getLocation().subtract(Vec3.atLowerCornerOf(hit.getDirection().getNormal()).scale(.001));
            Vec3 towardOwner = new Vec3(owner.getX() - target.x, 0, owner.getZ() - target.z);
            approach = towardOwner.horizontalDistanceSqr() < .01 ? new Vec3(1, 0, 0) : towardOwner.normalize();
            source = new BarrageMarker(level);
            source.setPos(target);
            nextReport = owner.server.getTickCount() + START_DELAY - REPORT_LEAD_TICKS;
        }

        boolean update(int now) {
            if (!matchActive(owner, match, level)) return false;
            if (remaining > 0 && now >= nextReport) {
                Shell shell = planShell(now + REPORT_LEAD_TICKS);
                shells.add(shell);
                RewardSounds.matchSound(level, match, shell.position(0), "strike_drop", .95f, .94f + level.random.nextFloat() * .12f);
                remaining--;
                nextReport = now + 10 + level.random.nextInt(21);
            }
            shells.removeIf(shell -> shell.advance(now));
            return remaining > 0 || !shells.isEmpty();
        }

        private Vec3 pickGround() {
            for (int attempt = 0; attempt < 32; attempt++) {
                double angle = level.random.nextDouble() * 2 * Math.PI;
                double distance = SCATTER_RADIUS * Math.sqrt(level.random.nextDouble());
                double x = target.x + distance * Math.cos(angle), z = target.z + distance * Math.sin(angle);
                if (x < area.minX || x >= area.maxX || z < area.minZ || z >= area.maxZ) continue;
                Vec3 ground = groundAt(x, z);
                if (ground != null) return ground;
            }
            Vec3 center = groundAt(target.x, target.z);
            return center != null ? center : target;
        }

        private Vec3 groundAt(double x, double z) {
            Vec3 top = new Vec3(x, terrain.ceiling() + .01, z);
            if (!level.hasChunkAt(BlockPos.containing(top))) return null;
            var hit = trace(top, new Vec3(x, Math.max(level.getMinBuildHeight(), area.minY - 2), z));
            // End just inside the surface so the last tick's ray also hits slabs and roofs.
            return hit.getType() == HitResult.Type.BLOCK ? hit.getLocation().add(0, -.001, 0) : null;
        }

        private BlockHitResult trace(Vec3 from, Vec3 to) {
            // In stacked arenas, only this room's terrain can intercept its shells.
            return terrain.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, source));
        }

        private Shell planShell(int launchTick) {
            Vec3 ground = pickGround();
            Vec3 side = approach;
            for (var arc : APPROACH_ARCS) {
                for (int heading = 0; heading < 4; heading++) {
                    if (clearApproach(arc, ground, side)) return new Shell(arc, ground, side, launchTick);
                    side = new Vec3(-side.z, 0, side.x);
                }
            }
            // A narrow shaft or an arena at the edge of loaded terrain may only be open above.
            double inward = ground.x - Math.floor(ground.x) < .5 ? 1 : -1;
            return new Shell(MortarArc.OVERHEAD, ground, new Vec3(inward, 0, 0), launchTick);
        }

        private boolean clearApproach(MortarArc arc, Vec3 ground, Vec3 side) {
            Vec3 from = arc.at(ground, side, 0);
            if (!level.hasChunkAt(BlockPos.containing(from))) return false;
            for (int tick = 5; tick <= MortarArc.FLIGHT_TICKS; tick += 5) {
                Vec3 to = arc.at(ground, side, tick);
                if (tick == MortarArc.FLIGHT_TICKS) to = to.add(0, .01, 0);
                if (!level.hasChunkAt(BlockPos.containing(to)) || trace(from, to).getType() == HitResult.Type.BLOCK) return false;
                from = to;
            }
            return true;
        }

        private final class Shell {
            final MortarArc arc;
            final Vec3 ground, side;
            final int launchTick;
            SupportAircraft model;
            boolean airburst;

            Shell(MortarArc arc, Vec3 ground, Vec3 side, int launchTick) {
                this.arc = arc;
                this.ground = ground;
                this.side = side;
                this.launchTick = launchTick;
            }

            Vec3 position(int age) {
                return arc.at(ground, side, age);
            }

            private void spawnModel() {
                Vec3 from = position(0);
                model = KillstreakMod.STRIKE_BOMB.get().create(level);
                if (model != null) {
                    model.setPos(from);
                    model.faceFlight(position(1).subtract(from));
                    if (!spawn(level, model, from, model.getYRot(), model.getXRot())) model = null;
                }
            }

            boolean advance(int now) {
                int age = now - launchTick;
                if (age < 0) return false;
                if (age == 0) {
                    spawnModel();
                    return false;
                }
                Vec3 from = position(age - 1), to = position(age);
                if (to.y < level.getMinBuildHeight() - 5 || !level.hasChunkAt(BlockPos.containing(to))) {
                    discardModel();
                    return true;
                }
                var hit = trace(from, to);
                boolean landed = hit.getType() == HitResult.Type.BLOCK;
                Vec3 end = landed ? hit.getLocation() : to;
                if (!airburst) {
                    Vec3 burst = to.y < from.y ? airburstPoint(from, end) : null;
                    MortarEffects.trail(level, match, from, burst != null ? burst : end);
                    if (burst != null) {
                        airburst = true;
                        discardModel();
                        MortarEffects.airburst(level, match, burst);
                    } else if (model != null) {
                        model.fly(end);
                    }
                }
                if (!landed) return false;
                discardModel();
                Vec3 impact = surface(hit);
                source.setPos(impact);
                var damaged = blastDamage(owner, match, source, impact, radius, damage, lethalRadius);
                MortarEffects.impact(level, match, impact, damaged, Math.min(lethalRadius, radius));
                return true;
            }

            private Vec3 airburstPoint(Vec3 from, Vec3 to) {
                // Sweep below the shell to interpolate the height crossing between ticks.
                var hit = trace(from.add(0, -AIRBURST_HEIGHT, 0), to.add(0, -AIRBURST_HEIGHT, 0));
                if (hit.getType() == HitResult.Type.BLOCK) return hit.getLocation().add(0, AIRBURST_HEIGHT, 0);
                // A raised ledge can enter the vertical gap sideways during this tick.
                return trace(to, to.add(0, -AIRBURST_HEIGHT, 0)).getType() == HitResult.Type.BLOCK ? to : null;
            }

            void discardModel() {
                if (model != null) {
                    model.discard();
                    model = null;
                }
            }
        }

        void close() {
            shells.forEach(Shell::discardModel);
        }
    }

    private static final class Helicopter {
        ServerPlayer owner;
        final StreakService.Match match;
        final SupportAircraft aircraft;
        final AABB area;
        final int start, end, hoverHeight = KillstreakConfig.HELICOPTER_HEIGHT.get();
        final float damage = KillstreakConfig.HELICOPTER_DAMAGE.get().floatValue();
        Vec3 velocity = Vec3.ZERO;
        Vec3 hoverCenter;
        ServerPlayer anchor;
        ServerPlayer target;
        int lockUntil, nextAnchor, arriveBy, nextShot, nextScan;
        boolean approaching = true;

        Helicopter(ServerPlayer owner, StreakService.Match match, SupportAircraft aircraft, int now) {
            this.owner = owner;
            this.match = match;
            this.aircraft = aircraft;
            this.area = match.room().mapArea().getBlockInclusiveAABB();
            anchor = owner;
            hoverCenter = owner.position();
            start = now;
            arriveBy = now + 100;
            end = now + KillstreakConfig.HELICOPTER_SECONDS.get() * 20;
        }

        boolean update(int now) {
            var level = (ServerLevel) aircraft.level();
            if (now >= end || !aircraft.isAlive()) return false;
            var pilot = activeOwner(owner, match, level);
            if (pilot == null) return false;
            owner = pilot;
            if (nextAnchor > 0 && now >= nextAnchor) selectAnchor(level, now);
            hover(level, now);
            if ((now - start) % 5 == 0) {
                RewardSounds.vehicleFeed(owner, match, aircraft, (float) velocity.horizontalDistance());
            }
            if (approaching || now < nextShot) return true;
            if (!visibleTarget(target, level)) {
                target = null;
                if (now < nextScan) return true;
                nextScan = now + 5;
                double distance = HELICOPTER_TARGET_RADIUS * HELICOPTER_TARGET_RADIUS;
                for (ServerPlayer candidate : level.players()) {
                    if (!visibleTarget(candidate, level)) continue;
                    double d = candidate.position().subtract(aircraft.position()).horizontalDistanceSqr();
                    if (d < distance) {
                        distance = d;
                        target = candidate;
                    }
                }
                lockUntil = now + 12;
            }
            if (target != null && now >= lockUntil) {
                Vec3 muzzle = aircraft.position().add(HindRig.muzzleOffset(aircraft.getYRot()));
                var bounds = target.getBoundingBox();
                if (clip(level, aircraft, muzzle, bounds.getCenter()).getType() == HitResult.Type.MISS) {
                    if (AircraftWeapons.fire(owner, match, aircraft, muzzle, HindRig.aim(muzzle, bounds, level.random),
                            AircraftWeapons.HELICOPTER, damage, 0)) nextShot = now + HELICOPTER_FIRE_INTERVAL;
                }
            }
            return true;
        }

        private boolean friendlyAnchor(ServerPlayer player) {
            if (player == null || !player.isAlive() || player.isSpectator() || player.level() != aircraft.level()
                    || !area.contains(player.position())) return false;
            var current = StreakService.match(player);
            return current != null && current.key().equals(match.key()) && current.team().equals(match.team());
        }

        private void selectAnchor(ServerLevel level, int now) {
            var nearby = level.players().stream()
                    .filter(player -> player != anchor && friendlyAnchor(player))
                    .filter(player -> level.hasChunkAt(player.blockPosition()))
                    .filter(player -> player.position().subtract(hoverCenter).horizontalDistanceSqr()
                            <= HELICOPTER_RELOCATE_RADIUS * HELICOPTER_RELOCATE_RADIUS)
                    .min(Comparator.comparingDouble(player -> player.position().subtract(hoverCenter).horizontalDistanceSqr()));
            if (nearby.isEmpty()) {
                nextAnchor = now + HELICOPTER_HOLD_TICKS;
                return;
            }
            anchor = nearby.get();
            hoverCenter = anchor.position();
            nextAnchor = 0;
            arriveBy = now + 240;
        }

        private void hover(ServerLevel level, int now) {
            Vec3 at = aircraft.position();
            Vec3 destination = hoverPoint(level, hoverCenter, hoverHeight);
            if (nextAnchor == 0 && (at.distanceToSqr(destination) <= 4 || approaching && now >= arriveBy)) {
                approaching = false;
                nextAnchor = now + HELICOPTER_HOLD_TICKS;
            } else if (nextAnchor == 0 && now >= arriveBy) {
                hoverCenter = new Vec3(at.x, hoverCenter.y, at.z);
                nextAnchor = now + HELICOPTER_HOLD_TICKS;
            }
            double t = (now - start) * .085;
            Vec3 goal = hoverPoint(level, hoverCenter.add(Math.sin(t) * 1.25, Math.cos(t * .67) * .31,
                    Math.cos(t * .87) * 1.12), hoverHeight);
            Vec3 requested = velocity.scale(.84).add(goal.subtract(at).scale(.036));
            double speed = approaching ? .99 : .67;
            if (requested.lengthSqr() > speed * speed) requested = requested.normalize().scale(speed);
            if (!level.hasChunkAt(BlockPos.containing(at.add(requested)))) requested = Vec3.ZERO;
            var box = aircraft.getBoundingBox();
            velocity = Entity.collideBoundingBox(aircraft, requested, box, level, level.getEntityCollisions(aircraft, box.expandTowards(requested)));
            Vec3 next = at.add(velocity);
            Vec3 facing = target != null ? target.position().subtract(next) : goal.subtract(at);
            float yaw = facing.horizontalDistanceSqr() < 1 ? aircraft.getYRot()
                    : (float) Math.toDegrees(Math.atan2(-facing.x, facing.z));
            aircraft.hoverAt(next, Mth.approachDegrees(aircraft.getYRot(), yaw, 4.2f));
        }

        boolean visibleTarget(ServerPlayer player, ServerLevel level) {
            return enemy(player, match, area) && player.level() == level
                    && player.position().subtract(aircraft.position()).horizontalDistanceSqr()
                    <= HELICOPTER_TARGET_RADIUS * HELICOPTER_TARGET_RADIUS
                    && clip(level, aircraft, aircraft.position().add(0, .3, 0), player.getBoundingBox().getCenter()).getType() == HitResult.Type.MISS;
        }
    }

    private SupportService() {}

    static boolean mortar(ServerPlayer owner, StreakService.Match match, int slot) {
        var level = owner.serverLevel();
        var from = owner.getEyePosition();
        var to = from.add(owner.getLookAngle().scale(78));
        var hit = clip(level, owner, from, to);
        var area = match.room().mapArea().getBlockInclusiveAABB();
        if (hit.getType() != HitResult.Type.BLOCK || !area.inflate(.25).contains(hit.getLocation())) return false;
        Vec3 destination = surface(hit);
        BARRAGES.add(new Barrage(owner, match, hit));
        level.sendParticles(ParticleTypes.FLAME, destination.x, destination.y + .04, destination.z, 8, .15, .02, .15, .01);
        return true;
    }

    static boolean helicopter(ServerPlayer owner, StreakService.Match match, int slot) {
        // One active patrol per team in this room. Another team can deploy independently.
        if (HELICOPTERS.stream().anyMatch(helo -> helo.aircraft.isAlive() && helo.match.key().equals(match.key())
                && helo.match.team().equals(match.team()))) return false;
        var aircraft = KillstreakMod.HELICOPTER.get().create(owner.serverLevel());
        if (aircraft == null) return false;
        var level = owner.serverLevel();
        var point = hoverPoint(level, owner.position(), KillstreakConfig.HELICOPTER_HEIGHT.get());
        if (!spawnHelicopter(level, aircraft, point, owner.getYRot())) return false;
        aircraft.health(KillstreakConfig.HELICOPTER_HEALTH.get());
        HELICOPTERS.add(new Helicopter(owner, match, aircraft, owner.server.getTickCount()));
        return true;
    }

    private static boolean spawnHelicopter(ServerLevel level, SupportAircraft aircraft, Vec3 hover, float heading) {
        for (int distance : new int[]{38, 24, 12}) {
            for (int offset : new int[]{0, 90, -90, 180}) {
                float yaw = heading + offset;
                Vec3 direction = Vec3.directionFromRotation(0, yaw);
                Vec3 start = hover.subtract(direction.scale(distance)).add(0, 4, 0);
                if (!level.hasChunkAt(BlockPos.containing(start))) continue;
                double clearance = start.y;
                for (int step = 0; step < distance; step += 4) {
                    BlockPos column = BlockPos.containing(hover.subtract(direction.scale(step)));
                    if (level.hasChunkAt(column)) clearance = Math.max(clearance,
                            level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ()) + 4.0);
                }
                Vec3 approach = new Vec3(start.x, clearance, start.z);
                if (!clearShot(level, aircraft, approach, hover)) continue;
                if (spawn(level, aircraft, approach, yaw)) return true;
            }
        }
        return false;
    }

    static UavRadarPacket.Point tracked(StreakService.MatchKey match, String team, AABB area) {
        for (var flight : HELICOPTERS) {
            var contact = flight.target;
            if (flight.match.key().equals(match) && flight.match.team().equals(team) && enemy(contact, flight.match, area)) {
                return new UavRadarPacket.Point((float) contact.getX(), (float) contact.getZ());
            }
        }
        return null;
    }

    static boolean canDamageHelicopter(SupportAircraft aircraft, DamageSource source) {
        var player = StreakService.playerSource(source.getEntity());
        if (player == null || !player.isAlive() || player.isSpectator()) return false;
        return HELICOPTERS.stream().anyMatch(helo -> helo.aircraft == aircraft && helo.match.room().canDealDamage()
                && StreakService.opponents(helo.match, StreakService.match(player)));
    }

    static Orbit orbit(ServerPlayer owner, StreakService.Match match) {
        var level = owner.serverLevel();
        var area = match.room().mapArea().getBlockInclusiveAABB();
        Vec3 mid = area.getCenter();
        Vec3 displacement = new Vec3(mid.x - owner.getX(), 0, mid.z - owner.getZ());
        if (displacement.horizontalDistance() > 23) mid = owner.position().add(displacement.normalize().scale(23));
        double radius = clamp(Math.max(area.getXsize(), area.getZsize()) * .52, 26, 46);
        double altitude = owner.getY() + KillstreakConfig.GUNSHIP_HEIGHT.get();
        for (int step = 0; step < 48; step++) {
            double angle = step * Math.PI / 24;
            var point = BlockPos.containing(mid.x + Math.cos(angle) * radius, altitude, mid.z + Math.sin(angle) * radius);
            if (level.hasChunkAt(point)) altitude = Math.max(altitude, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    point.getX(), point.getZ()) + 15);
        }
        return new Orbit(new Vec3(mid.x, altitude, mid.z), radius, .010, owner.server.getTickCount());
    }

    private static Vec3 hoverPoint(ServerLevel level, Vec3 anchor, int height) {
        BlockPos column = BlockPos.containing(anchor);
        double altitude = anchor.y + height;
        if (level.hasChunkAt(column)) altitude = Math.max(altitude, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                column.getX(), column.getZ()) + 3.4);
        return new Vec3(anchor.x, altitude, anchor.z);
    }

    static boolean spawn(ServerLevel level, SupportAircraft aircraft, Vec3 start) {
        return spawn(level, aircraft, start, 0);
    }

    private static boolean spawn(ServerLevel level, SupportAircraft aircraft, Vec3 start, float yaw) {
        return spawn(level, aircraft, start, yaw, 0);
    }

    private static boolean spawn(ServerLevel level, SupportAircraft aircraft, Vec3 start, float yaw, float pitch) {
        if (!level.hasChunkAt(BlockPos.containing(start))) return false;
        aircraft.moveTo(start.x, start.y, start.z, yaw, pitch);
        return level.noCollision(aircraft, aircraft.getBoundingBox()) && level.addFreshEntity(aircraft);
    }

    static boolean gunshipShot(ServerPlayer owner, StreakService.Match match, SupportAircraft craft,
                             StreakNetwork.PilotInput input, Cannon gun) {
        Vec3 direction = Vec3.directionFromRotation(gunshipPitch(input.pitch()), input.yaw());
        Vec3 muzzle = craft.position().add(0, -.86, 0).add(direction.scale(.9));
        return AircraftWeapons.fire(owner, match, craft, muzzle, direction, gun.ordinal(), (float) gun.damage.getAsDouble(),
                (float) gun.radius.getAsDouble());
    }

    static float gunshipPitch(float pitch) { return Math.max(20, Math.min(89, pitch)); }

    static void tick(MinecraftServer server, int now) {
        BARRAGES.removeIf(barrage -> {
            if (barrage.owner.server == server && barrage.update(now)) return false;
            barrage.close();
            return true;
        });
        HELICOPTERS.removeIf(helo -> {
            if (helo.owner.server == server && helo.update(now)) return false;
            helo.aircraft.discard();
            return true;
        });
    }

    static void clear() {
        BARRAGES.forEach(Barrage::close);
        BARRAGES.clear();
        HELICOPTERS.forEach(helo -> helo.aircraft.discard());
        HELICOPTERS.clear();
    }

    static boolean matchActive(ServerPlayer owner, StreakService.Match deployment, ServerLevel level) {
        var live = StreakService.match(owner);
        return owner.server.getPlayerList().getPlayer(owner.getUUID()) == owner && owner.level() == level && live != null
                && live.key().equals(deployment.key()) && live.team().equals(deployment.team()) && live.room().canDealDamage();
    }

    static ServerPlayer activeOwner(ServerPlayer owner, StreakService.Match deployment, ServerLevel level) {
        var connected = owner.server.getPlayerList().getPlayer(owner.getUUID());
        return connected != null && matchActive(connected, deployment, level) ? connected : null;
    }

    static boolean usesVehicleDamageSource(ServerPlayer owner, StreakService.Match match) {
        if (owner.isAlive() && !owner.isSpectator()) return false;
        // These modes reject damage from an infantry player whose life has ended.
        return switch (match.room().gameType()) {
            case "control", "hardpoint", "infected" -> true;
            default -> false;
        };
    }

    static boolean enemy(ServerPlayer player, StreakService.Match match, AABB area) {
        return player != null && player.isAlive() && !player.isSpectator() && area.contains(player.position())
                && StreakService.opponents(match, StreakService.match(player));
    }

    static void blastDamage(ServerPlayer owner, StreakService.Match team, Entity source, Vec3 center, double radius, float damage) {
        blastDamage(owner, team, source, center, radius, damage, 0);
    }

    private static Map<ServerPlayer, Double> blastDamage(ServerPlayer owner, StreakService.Match team, Entity source,
                                                         Vec3 center, double radius, float damage, double lethalRadius) {
        if (damage <= 0 || radius <= 0) return Map.of();
        boolean mortar = source instanceof BarrageMarker;
        Map<ServerPlayer, Double> damageDistancesSquared = mortar ? new HashMap<>() : Map.of();
        double innerRadius = Mth.clamp(lethalRadius, 0, radius);
        var level = owner.serverLevel();
        var area = team.room().mapArea().getBlockInclusiveAABB();
        var cause = level.damageSources().explosion(source,
                !mortar && usesVehicleDamageSource(owner, team) ? null : owner);
        for (var player : level.players()) {
            boolean self = player == owner && player.isAlive() && !player.isSpectator() && area.contains(player.position());
            if (!self && !enemy(player, team, area)) continue;
            AABB bounds = player.getBoundingBox();
            Vec3 target = bounds.getCenter();
            double distanceSquared = mortar ? bounds.distanceToSqr(center) : center.distanceToSqr(target);
            boolean lethal = innerRadius > 0 && distanceSquared <= innerRadius * innerRadius;
            if ((!lethal && distanceSquared >= radius * radius) || !clearShot(level, source, center, target)) continue;
            // Some CDP modes reject a self-attributed explosion as friendly fire.
            DamageSource hit = self ? level.damageSources().explosion(null, null) : cause;
            if (lethal) hit = new LethalBlastSource(hit);
            float amount = lethal ? lethalBlastDamage(player, hit)
                    : (float) (damage * ((radius - Math.sqrt(distanceSquared)) / (radius - innerRadius)));
            float health = player.getHealth(), absorption = player.getAbsorptionAmount();
            if (self) StreakService.hurtByOwnBlast(player, hit, amount);
            else player.hurt(hit, amount);
            // Some match modes restore health immediately and move the eliminated player to spectator.
            if (mortar && (player.getHealth() < health || player.getAbsorptionAmount() < absorption || player.isSpectator())) {
                damageDistancesSquared.put(player, distanceSquared);
            }
        }
        return damageDistancesSquared;
    }

    private static final class LethalBlastSource extends DamageSource {
        LethalBlastSource(DamageSource explosion) {
            super(explosion.typeHolder(), explosion.getDirectEntity(), explosion.getEntity());
        }

        // This PvP radius should give the same result on every world difficulty.
        @Override public boolean scalesWithDifficulty() { return false; }

        @Override public boolean is(TagKey<DamageType> tag) {
            // Apply this shell's full damage even when another hit just started the normal hurt cooldown.
            return tag.equals(DamageTypeTags.BYPASSES_COOLDOWN) || super.is(tag);
        }
    }

    private static float lethalBlastDamage(ServerPlayer player, DamageSource source) {
        float needed = player.getHealth() + player.getAbsorptionAmount() + 1;
        var resistance = player.getEffect(MobEffects.DAMAGE_RESISTANCE);
        if (resistance != null) needed *= 5f / Math.max(1, 4 - resistance.getAmplifier());
        int protection = EnchantmentHelper.getDamageProtection(player.getArmorSlots(), source);
        needed /= CombatRules.getDamageAfterMagicAbsorb(1f, protection);
        // Armor stops a smaller fraction of a stronger hit, so its reduction here is an upper bound.
        float afterArmor = CombatRules.getDamageAfterAbsorb(needed, player.getArmorValue(),
                (float) player.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
        return needed * (needed / afterArmor);
    }

    static boolean clearShot(ServerLevel level, Entity source, Vec3 from, Vec3 to) {
        return clip(level, source, from, to).getType() == HitResult.Type.MISS;
    }

    private static BlockHitResult clip(ServerLevel level, Entity source, Vec3 from, Vec3 to) {
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, source));
    }

    private static Vec3 surface(BlockHitResult hit) {
        return hit.getLocation().add(Vec3.atLowerCornerOf(hit.getDirection().getNormal()).scale(.06));
    }

    private static double clamp(double n, double min, double max) { return Math.max(min, Math.min(max, n)); }
}
