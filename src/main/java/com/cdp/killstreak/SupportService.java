package com.cdp.killstreak;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.DoubleSupplier;

final class SupportService {
    private static final List<Barrage> BARRAGES = new ArrayList<>();
    private static final List<Helicopter> HELICOPTERS = new ArrayList<>();
    private static final int WAVE_INTERVAL = 34;
    private static final int MORTAR_TRAVEL = 26;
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

    private static final double JET_SPEED = 3.85;
    private static final double JET_OUTSIDE_MARGIN = 64;
    private static final TicketType<Integer> STRIKE_ROUTE = TicketType.create("cdp_killstreak_strike", Integer::compare, 40);

    record StrikeRoute(Vec3 release, Vec3 velocity, int approachTicks, int departureTicks) {
        Vec3 at(int age) { return release.add(velocity.scale(age - approachTicks)); }
    }

    static StrikeRoute strikeRoute(AABB area, Vec3 target, double altitude) {
        double x = target.x < area.getCenter().x ? area.maxX : area.minX;
        double z = target.z < area.getCenter().z ? area.maxZ : area.minZ;
        Vec3 corner = new Vec3(x, target.y, z);
        Vec3 inward = target.subtract(corner).normalize();
        double exitX = inward.x == 0 ? Double.POSITIVE_INFINITY
                : ((inward.x > 0 ? area.maxX : area.minX) - target.x) / inward.x;
        double exitZ = inward.z == 0 ? Double.POSITIVE_INFINITY
                : ((inward.z > 0 ? area.maxZ : area.minZ) - target.z) / inward.z;
        int approach = (int) Math.ceil((corner.distanceTo(target) + JET_OUTSIDE_MARGIN) / JET_SPEED);
        int departure = (int) Math.ceil((Math.min(exitX, exitZ) + JET_OUTSIDE_MARGIN) / JET_SPEED);
        return new StrikeRoute(new Vec3(target.x, altitude, target.z), inward.scale(JET_SPEED), approach, departure);
    }

    private static final class Flyover {
        final SupportAircraft jet;
        final StrikeRoute route;
        final int start;
        final Set<ChunkPos> tickets = new HashSet<>();
        boolean spawned;

        Flyover(SupportAircraft jet, StrikeRoute route, int start) {
            this.jet = jet;
            this.route = route;
            this.start = start;
        }

        void trackRoute(ServerLevel level, int age) {
            if (jet == null) return;
            var next = new HashSet<ChunkPos>();
            for (int offset = 0; offset <= 24; offset += 4) {
                next.add(new ChunkPos(BlockPos.containing(route.at(age + offset))));
            }
            var chunks = level.getChunkSource();
            tickets.removeIf(chunk -> {
                if (next.contains(chunk)) return false;
                chunks.removeRegionTicket(STRIKE_ROUTE, chunk, 2, jet.getId());
                return true;
            });
            for (var chunk : next) chunks.addRegionTicket(STRIKE_ROUTE, chunk, 2, jet.getId());
            tickets.addAll(next);
        }

        void close(ServerLevel level) {
            if (jet == null) return;
            if (spawned) jet.discard();
            for (var chunk : tickets) level.getChunkSource().removeRegionTicket(STRIKE_ROUTE, chunk, 2, jet.getId());
            tickets.clear();
        }
    }
    private record Shell(SupportAircraft model, Vec3 top, Vec3 impact, int launched) {
        Vec3 position(int now) {
            double progress = Mth.clamp((now - launched) / (double) MORTAR_TRAVEL, 0, 1);
            return top.lerp(impact, progress * (.36 + .64 * progress));
        }
    }

    static final class BarrageMarker extends Marker {
        BarrageMarker(ServerLevel level) { super(EntityType.MARKER, level); }
    }

    private static final class Barrage {
        final ServerPlayer owner;
        final StreakService.Match match;
        final Vec3 target;
        final BarrageMarker source;
        final AABB area;
        final int cruiseHeight = KillstreakConfig.MORTAR_HEIGHT.get();
        final double radius = KillstreakConfig.MORTAR_RADIUS.get();
        final float damage = KillstreakConfig.MORTAR_DAMAGE.get().floatValue();
        final List<Shell> shells = new ArrayList<>();
        int waves = KillstreakConfig.MORTAR_WAVES.get();
        final List<Flyover> passes = new ArrayList<>();
        int nextWave;

        Barrage(ServerPlayer owner, StreakService.Match match, Vec3 target) {
            this.owner = owner;
            this.match = match;
            this.target = target;
            source = new BarrageMarker(owner.serverLevel());
            source.setPos(target);
            area = match.room().mapArea().getBlockInclusiveAABB();
            nextWave = owner.server.getTickCount() + 16;
        }

        boolean update(int now) {
            var level = (ServerLevel) source.level();
            if (!matchActive(owner, match, level)) return false;
            if (waves > 0 && now >= nextWave) {
                waves--;
                nextWave = now + WAVE_INTERVAL;
                passes.add(beginPass(level, now));
            }
            passes.removeIf(pass -> !advancePass(level, pass, now));
            shells.removeIf(shell -> {
                Vec3 at = shell.position(now), prior = shell.position(now - 1);
                if (!level.hasChunkAt(BlockPos.containing(at))) {
                    if (shell.model() != null) shell.model().discard();
                    return true;
                }
                var hit = clip(level, source, prior, at);
                if (hit.getType() == HitResult.Type.BLOCK || now >= shell.launched() + MORTAR_TRAVEL) {
                    if (shell.model() != null) shell.model().discard();
                    explosion(owner, match, source, hit.getType() == HitResult.Type.BLOCK ? surface(hit) : shell.impact(), radius, damage);
                    return true;
                }
                if (shell.model() != null) shell.model().fly(at);
                level.sendParticles(ParticleTypes.SMOKE, at.x, at.y + .3, at.z, 1, .015, .02, .015, .005);
                return false;
            });
            return waves > 0 || !passes.isEmpty() || !shells.isEmpty();
        }

        private boolean advancePass(ServerLevel level, Flyover pass, int now) {
            int age = now - pass.start;
            int release = pass.route.approachTicks();
            if (age >= release + pass.route.departureTicks()) {
                pass.close(level);
                return false;
            }
            if (age % 4 == 0) pass.trackRoute(level, age);
            Vec3 position = pass.route.at(age);
            if (pass.jet != null && level.hasChunkAt(BlockPos.containing(position))) {
                var horizontal = new Vec3(position.x, area.getCenter().y, position.z);
                if (!pass.spawned && age < release && !area.inflate(12).contains(horizontal)) {
                    Vec3 direction = pass.route.velocity();
                    float yaw = (float) Math.toDegrees(Math.atan2(-direction.x, direction.z));
                    pass.spawned = spawn(level, pass.jet, position, yaw);
                } else if (pass.spawned && pass.jet.isAlive()) {
                    pass.jet.fly(position);
                }
            }
            if (age == release - 11) RewardSounds.matchSound(level, match, position, "strike_flyby", 1.36f, 1f);
            if (age >= release && age < release + 5) drop(level, position, now, age - release);
            return true;
        }

        private Flyover beginPass(ServerLevel level, int now) {
            double altitude = target.y + cruiseHeight;
            var route = strikeRoute(area, target, altitude);
            int end = route.approachTicks() + route.departureTicks();
            for (int age = 0; age <= end; age += Math.max(4, end / 64)) {
                var column = BlockPos.containing(route.at(age));
                if (level.hasChunkAt(column)) altitude = Math.max(altitude, level.getHeight(
                        Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ()) + 7);
            }
            var jet = KillstreakMod.STRIKE_JET.get().create(level);
            return new Flyover(jet, strikeRoute(area, target, altitude), now);
        }

        private void drop(ServerLevel level, Vec3 jet, int now, int index) {
            double angle = level.random.nextDouble() * Math.PI * 2;
            double distance = index == 0 ? 0 : Math.sqrt(level.random.nextDouble()) * radius;
            double x = clamp(target.x + Math.cos(angle) * distance, area.minX + .5, area.maxX - .5);
            double z = clamp(target.z + Math.sin(angle) * distance, area.minZ + .5, area.maxZ - .5);
            var bottom = new Vec3(x, Math.max(level.getMinBuildHeight(), area.minY - 2), z);
            if (!level.hasChunkAt(BlockPos.containing(bottom))) return;
            Vec3 release = jet.add(0, -.65, 0);
            var hit = clip(level, source, new Vec3(x, release.y, z), bottom);
            if (hit.getType() != HitResult.Type.BLOCK) return;
            var bomb = KillstreakMod.STRIKE_BOMB.get().create(level);
            if (bomb != null && !spawn(level, bomb, release)) bomb = null;
            shells.add(new Shell(bomb, release, surface(hit), now));
            if (index == 0 || index == 3) RewardSounds.matchSound(level, match, release,
                    "strike_drop", index == 0 ? 1.28f : .65f, index == 0 ? .93f : 1.1f);
        }

        void close() {
            var level = (ServerLevel) source.level();
            for (var pass : passes) pass.close(level);
            for (Shell shell : shells) if (shell.model() != null) shell.model().discard();
        }
    }

    private static final class Helicopter {
        final ServerPlayer owner;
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
            if (now >= end || !aircraft.isAlive() || !matchActive(owner, match, level)) return false;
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
        BARRAGES.add(new Barrage(owner, match, destination));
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
        if (!level.hasChunkAt(BlockPos.containing(start))) return false;
        aircraft.moveTo(start.x, start.y, start.z, yaw, 0);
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

    static boolean enemy(ServerPlayer player, StreakService.Match match, AABB area) {
        return player != null && player.isAlive() && !player.isSpectator() && area.contains(player.position())
                && StreakService.opponents(match, StreakService.match(player));
    }

    private static void explosion(ServerPlayer owner, StreakService.Match team, Entity source, Vec3 center, double radius, float damage) {
        blastDamage(owner, team, source, center, radius, damage);
        var level = owner.serverLevel();
        RewardSounds.matchSound(level, team, center, "strike_impact", 1.42f, .94f + level.random.nextFloat() * .12f);
        double spread = Mth.clamp(radius * .28, 1.05, 3.6);
        for (var listener : level.players()) {
            if (listener.distanceToSqr(center) > 150 * 150 || !RewardSounds.inMatch(listener, team)) continue;
            level.sendParticles(listener, ParticleTypes.EXPLOSION_EMITTER, true, center.x, center.y + .42, center.z,
                    3, spread * .32, .4, spread * .32, 0);
            level.sendParticles(listener, ParticleTypes.LARGE_SMOKE, true, center.x, center.y + .66, center.z,
                    18, spread * .64, .60, spread * .64, .065);
            level.sendParticles(listener, ParticleTypes.CAMPFIRE_COSY_SMOKE, true, center.x, center.y + .73, center.z,
                    9, spread * .47, .29, spread * .47, .026);
            level.sendParticles(listener, ParticleTypes.POOF, true, center.x, center.y + .35, center.z,
                    12, spread * .8, .23, spread * .8, .085);
        }
    }

    static void blastDamage(ServerPlayer owner, StreakService.Match team, Entity source, Vec3 center, double radius, float damage) {
        if (damage <= 0 || radius <= 0) return;
        var level = owner.serverLevel();
        var area = team.room().mapArea().getBlockInclusiveAABB();
        var cause = level.damageSources().explosion(source, owner);
        for (var player : level.players()) {
            boolean self = player == owner && player.isAlive() && !player.isSpectator() && area.contains(player.position());
            if (!self && !enemy(player, team, area)) continue;
            Vec3 target = player.getBoundingBox().getCenter();
            double distance = center.distanceTo(target);
            if (distance < radius && clip(level, source, center, target).getType() == HitResult.Type.MISS) {
                float amount = (float) (damage * (1 - distance / radius));
                if (self) StreakService.hurtByOwnBlast(player, amount);
                else player.hurt(cause, amount);
            }
        }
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
