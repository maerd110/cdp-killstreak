package com.cdp.killstreak;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class CarePackageService {
    static final int BONUS_SLOT = 3;
    static final double CLAIM_RANGE = 3.2;
    static final double CARRY_HEIGHT = 3.12;
    private static final int TOUCHDOWN = 160;
    private static final int RELEASE = 125;
    private static final int MARKER_LIMIT = 76;
    private static final int EXPIRE = TOUCHDOWN + 900;
    private static final int INFECTION_INTERVAL = 45 * 20;
    private static final int SITE_RETRY = 5 * 20;
    private static final double DROP_HEIGHT = 15;
    private static final List<Delivery> DELIVERIES = new ArrayList<>();
    private static final Map<UUID, Claim> CLAIMS = new HashMap<>();
    private static final Map<StreakService.MatchKey, Integer> INFECTION_DROPS = new HashMap<>();

    private CarePackageService() {}

    static boolean available() { return StreakRewards.ALL.stream().anyMatch(CarePackageService::inPool); }

    private static boolean inPool(StreakRewards.Reward reward) {
        return reward != StreakRewards.CARE_PACKAGE && reward.enabled();
    }

    static int secondsUntilInfectionDrop(StreakService.MatchKey match, int now) {
        Integer deadline = INFECTION_DROPS.get(match);
        return deadline == null ? 0 : Math.max(1, (deadline - now + 19) / 20);
    }

    static boolean throwMarker(ServerPlayer player, StreakService.Match match, int slot) {
        if (!available()) return false;
        var level = player.serverLevel();
        Vec3 look = player.getLookAngle();
        Vec3 start = player.getEyePosition().add(look.scale(.12));
        var marker = spawn(level, KillstreakMod.CARE_MARKER.get(), start, CarePackageEntity.Stage.MARKER, player.getYRot());
        if (marker == null) return false;
        DELIVERIES.add(new Delivery(player, match, marker, look.scale(.86).add(0, .19, 0), slot));
        play(level, match, start, SoundEvents.SNOWBALL_THROW, .58f, .83f);
        return true;
    }

    private static CarePackageEntity spawn(ServerLevel level, net.minecraft.world.entity.EntityType<CarePackageEntity> type,
                                           Vec3 position, CarePackageEntity.Stage stage, float yaw) {
        CarePackageEntity entity = type.create(level);
        if (entity == null) return null;
        entity.stage(stage);
        entity.moveTo(position.x, position.y, position.z, yaw, 0);
        return level.addFreshEntity(entity) ? entity : null;
    }

    static void tick(MinecraftServer server, int now) {
        scheduleInfectionDrops(server, now);
        for (var iterator = DELIVERIES.iterator(); iterator.hasNext();) {
            Delivery delivery = iterator.next();
            if (!delivery.tick(server, now)) {
                delivery.cleanUp();
                iterator.remove();
            }
        }
        for (var iterator = CLAIMS.values().iterator(); iterator.hasNext();) {
            Claim claim = iterator.next();
            if (!claim.tick(now)) iterator.remove();
        }
    }

    private static void scheduleInfectionDrops(MinecraftServer server, int now) {
        Map<StreakService.MatchKey, ScheduledRoom> rooms = new HashMap<>();
        if (StreakRewards.CARE_PACKAGE.enabled() && available()) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                var match = StreakService.match(player);
                if (match != null && match.survivor() && StreakService.canPilot(player, match)) {
                    rooms.putIfAbsent(match.key(), new ScheduledRoom(player, match));
                }
            }
        }
        INFECTION_DROPS.keySet().retainAll(rooms.keySet());
        for (var entry : rooms.entrySet()) {
            var key = entry.getKey();
            if (now < INFECTION_DROPS.computeIfAbsent(key, ignored -> now + INFECTION_INTERVAL)) continue;
            var room = entry.getValue();
            boolean scheduled = tryInfectionDrop(room.survivor(), room.match(), now);
            INFECTION_DROPS.put(key, now + (scheduled ? INFECTION_INTERVAL : SITE_RETRY));
        }
    }

    private static boolean tryInfectionDrop(ServerPlayer survivor, StreakService.Match match, int now) {
        var level = survivor.serverLevel();
        AABB bounds = match.room().mapArea().getBlockInclusiveAABB();
        if (bounds.getXsize() < 1.78 || bounds.getZsize() < 1.78) return false;
        AABB arena = bounds.deflate(.84, 0, .84);
        for (int i = 0; i < 24; i++) {
            double x = Mth.lerp(level.random.nextDouble(), arena.minX, arena.maxX);
            double z = Mth.lerp(level.random.nextDouble(), arena.minZ, arena.maxZ);
            double top = Math.min(arena.maxY - .02, level.getMaxBuildHeight() - 1);
            double bottom = Math.max(arena.minY - .03, level.getMinBuildHeight());
            var column = BlockPos.containing(x, top, z);
            if (bottom >= top || !level.hasChunkAt(column) || !level.getWorldBorder().isWithinBounds(column)) continue;
            var hit = level.clip(new ClipContext(new Vec3(x, top, z), new Vec3(x, bottom, z),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, survivor));
            if (hit.getType() != HitResult.Type.BLOCK || hit.getDirection() != Direction.UP
                    || !level.getFluidState(hit.getBlockPos()).isEmpty()) continue;
            Vec3 ground = hit.getLocation().add(0, .013, 0);
            if (DELIVERIES.stream().anyMatch(drop -> drop.match.key().equals(match.key())
                    && drop.ground != null && drop.ground.distanceToSqr(ground) < 16)) continue;
            var delivery = new Delivery(level, match, ground, level.random.nextFloat() * 360, now);
            if (!delivery.startApproach(0)) continue;
            DELIVERIES.add(delivery);
            for (ServerPlayer player : level.players()) {
                if (RewardSounds.inMatch(player, match)) {
                    player.displayClientMessage(Component.translatable("message.cdp_killstreak.infection_airdrop"), true);
                }
            }
            return true;
        }
        return false;
    }

    static void claimInput(ServerPlayer player, int target) {
        if (target < 0) {
            clearClaim(player);
            return;
        }
        int now = player.server.getTickCount();
        Claim existing = CLAIMS.get(player.getUUID());
        if (existing != null && existing.delivery.crate.getId() == target && existing.player == player) {
            existing.until = now + 9;
            return;
        }
        clearClaim(player);
        var match = StreakService.match(player);
        for (Delivery delivery : DELIVERIES) {
            if (delivery.crate == null || delivery.crate.getId() != target || !delivery.canClaim(player, match)) continue;
            if (!StreakService.hasBonusSpace(player, match)) {
                player.displayClientMessage(Component.translatable("message.cdp_killstreak.care_slot_full"), true);
                return;
            }
            CLAIMS.put(player.getUUID(), new Claim(player, delivery, delivery.requiredTicks(player, match), now));
            return;
        }
    }

    static void clearClaim(ServerPlayer player) {
        Claim claim = CLAIMS.remove(player.getUUID());
        if (claim != null) claim.sync(0);
    }

    static void stop() {
        DELIVERIES.forEach(Delivery::cleanUp);
        DELIVERIES.clear();
        CLAIMS.clear();
        INFECTION_DROPS.clear();
    }

    static float smooth(float x) { return x * x * (3 - 2 * x); }

    private static void play(ServerLevel level, StreakService.Match match, Vec3 at, SoundEvent sound,
                             float volume, float pitch) {
        var packet = new ClientboundSoundPacket(Holder.direct(sound), SoundSource.PLAYERS,
                at.x, at.y, at.z, volume, pitch, level.random.nextLong());
        double range = sound.getRange(volume);
        for (ServerPlayer listener : level.players()) {
            if (listener.distanceToSqr(at) <= range * range && RewardSounds.inMatch(listener, match)) {
                listener.connection.send(packet);
            }
        }
    }

    private static final class Claim {
        final ServerPlayer player;
        final Delivery delivery;
        final int started;
        final int required;
        int until;

        Claim(ServerPlayer player, Delivery delivery, int required, int now) {
            this.player = player;
            this.delivery = delivery;
            this.required = required;
            started = now;
            until = now + 9;
            sync(1);
        }

        boolean tick(int now) {
            var match = StreakService.match(player);
            if (now >= until || !delivery.canClaim(player, match) || delivery.requiredTicks(player, match) != required
                    || !StreakService.hasBonusSpace(player, match)) {
                sync(0);
                return false;
            }
            int elapsed = now - started;
            if (elapsed < required) {
                if (elapsed % 3 == 0) sync(Math.max(1, elapsed));
                return true;
            }
            if (delivery.claim(player, match, now)) sync(required);
            else sync(0);
            return false;
        }

        void sync(int elapsed) {
            if (!player.hasDisconnected()) StreakNetwork.careProgress(player, delivery.crate.getId(), elapsed, required);
        }
    }

    private static final class Delivery {
        final UUID owner;
        final StreakService.Match match;
        final ServerLevel level;
        final CarePackageEntity marker;
        final int thrown, sourceSlot;
        final float markerYaw;
        Vec3 markerVelocity;
        Vec3 ground;
        Route route;
        CarePackageEntity carrier, crate;
        int approachStart, opened = -1;
        double flightHeight;

        Delivery(ServerPlayer player, StreakService.Match match, CarePackageEntity marker, Vec3 motion, int slot) {
            this.owner = player.getUUID();
            this.match = match;
            this.level = player.serverLevel();
            this.marker = marker;
            this.markerYaw = player.getYRot();
            this.markerVelocity = motion;
            thrown = player.server.getTickCount();
            sourceSlot = slot;
        }

        Delivery(ServerLevel level, StreakService.Match match, Vec3 ground, float yaw, int now) {
            this.level = level;
            this.match = match;
            this.ground = ground;
            markerYaw = yaw;
            thrown = now;
            owner = null;
            marker = null;
            sourceSlot = -1;
        }

        boolean scheduled() { return owner == null; }

        boolean tick(MinecraftServer server, int now) {
            if (level.players().stream().noneMatch(p -> {
                var live = StreakService.match(p);
                return live != null && live.key().equals(match.key()) && (!scheduled() || live.survivor());
            })) return false;
            int elapsed = now - thrown;
            if (elapsed > EXPIRE || opened >= 0 && now - opened >= 22) return false;
            if (ground == null) {
                if (elapsed > MARKER_LIMIT || marker.isRemoved() || !moveMarker(elapsed)) {
                    refund(server);
                    return false;
                }
                if (ground == null) return true;
                if (!startApproach(elapsed)) {
                    refund(server);
                    return false;
                }
            }
            if (elapsed < TOUCHDOWN + 88 && elapsed % (elapsed < TOUCHDOWN ? 3 : 6) == 0) smoke(elapsed);
            if (elapsed < RELEASE + 62 && carrier != null) fly(elapsed);
            else if (carrier != null) carrier.discard();
            if (elapsed == RELEASE && !drop()) {
                refund(server);
                return false;
            }
            if (crate != null && elapsed >= RELEASE && elapsed <= TOUCHDOWN) fall(elapsed);
            if (elapsed == TOUCHDOWN && marker != null) marker.discard();
            return true;
        }

        private boolean moveMarker(int elapsed) {
            Vec3 start = marker.position();
            Vec3 end = start.add(markerVelocity);
            if (end.y < level.getMinBuildHeight() || !level.hasChunkAt(BlockPos.containing(end))) return false;
            var impact = level.clip(new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, marker));
            if (impact.getType() == HitResult.Type.BLOCK) {
                Vec3 normal = Vec3.atLowerCornerOf(impact.getDirection().getNormal());
                Vec3 contact = impact.getLocation();
                marker.pose(contact.add(normal.scale(.025)), markerYaw, 0, 0);
                if (impact.getDirection() == Direction.UP && markerVelocity.y < 0) {
                    ground = contact.add(0, .013, 0);
                    return true;
                }
                markerVelocity = markerVelocity.subtract(normal.scale(1.38 * markerVelocity.dot(normal))).scale(.72);
                if (markerVelocity.lengthSqr() > .035) play(level, match, contact, SoundEvents.CHAIN_HIT, .24f, 1.32f);
            } else marker.pose(end, markerYaw, elapsed * 26 % 360, 0);
            markerVelocity = markerVelocity.scale(.986).add(0, -.043, 0);
            return true;
        }

        private boolean startApproach(int elapsed) {
            AABB area = match.room().mapArea().getBlockInclusiveAABB();
            if (!area.contains(ground) || ground.y + DROP_HEIGHT + CARRY_HEIGHT + 5 >= level.getMaxBuildHeight()) return false;
            AABB space = new AABB(ground.x - .83, ground.y, ground.z - .83,
                    ground.x + .83, ground.y + DROP_HEIGHT + CARRY_HEIGHT + 1.8, ground.z + .83);
            if (level.getBlockCollisions(marker, space).iterator().hasNext()) return false;
            flightHeight = ground.y + DROP_HEIGHT + CARRY_HEIGHT;
            route = pickRoute(43);
            if (route == null) route = pickRoute(27);
            if (route == null) route = pickRoute(16);
            if (route == null) return false;
            approachStart = elapsed;
            carrier = spawn(level, KillstreakMod.CARE_CARRIER.get(), flightPoint(route, true, 0),
                    CarePackageEntity.Stage.CARRYING, route.yaw());
            if (carrier == null) return false;
            play(level, match, ground, SoundEvents.FLINTANDSTEEL_USE, .53f, .82f);
            return true;
        }

        private Route pickRoute(double distance) {
            for (float angle : new float[]{0, 90, -90, 180, 45, -45}) {
                float yaw = markerYaw + angle;
                Vec3 axis = Vec3.directionFromRotation(0, yaw).scale(distance);
                double entry = routeHeight(axis.scale(-1));
                double exit = routeHeight(axis);
                if (Math.max(entry, exit) + 3 >= level.getMaxBuildHeight()) continue;
                var candidate = new Route(axis, yaw, entry, exit);
                if (clearRoute(candidate)) return candidate;
            }
            return null;
        }

        private double routeHeight(Vec3 track) {
            double height = flightHeight;
            for (int i = 1; i <= 15; i++) {
                var point = BlockPos.containing(ground.add(track.scale(i / 15.0)));
                if (level.hasChunkAt(point)) {
                    height = Math.max(height, level.getHeight(Heightmap.Types.MOTION_BLOCKING, point.getX(), point.getZ()) + 6);
                }
            }
            return height;
        }

        private boolean clearRoute(Route candidate) {
            for (int i = 0; i <= 32; i++) {
                boolean inbound = i <= 16;
                Vec3 point = flightPoint(candidate, inbound, (inbound ? i : i - 16) / 16f);
                if (!level.hasChunkAt(BlockPos.containing(point))) return false;
                var hull = new AABB(point.x - 2.6, point.y - (inbound ? CARRY_HEIGHT : 1), point.z - 2.6,
                        point.x + 2.6, point.y + 2.3, point.z + 2.6);
                if (level.getBlockCollisions(marker, hull).iterator().hasNext()) return false;
            }
            return true;
        }

        private Vec3 flightPoint(Route route, boolean inbound, float eased) {
            Vec3 horizontal = ground.add(route.axis().scale(inbound ? eased - 1 : eased));
            double altitude = inbound ? Mth.lerp(eased, route.entry(), flightHeight)
                    : Mth.lerp(eased, flightHeight, route.exit());
            return new Vec3(horizontal.x, altitude, horizontal.z);
        }

        private void fly(int elapsed) {
            boolean beforeRelease = elapsed < RELEASE;
            float progress = beforeRelease ? (elapsed - approachStart) / (float) (RELEASE - approachStart)
                    : (elapsed - RELEASE) / 62f;
            float eased = smooth(Mth.clamp(progress, 0, 1));
            float surge = Mth.sin(progress * Mth.PI);
            carrier.pose(flightPoint(route, beforeRelease, eased), route.yaw(),
                    (beforeRelease ? -7 : 9) * surge, (beforeRelease ? -6 : 11) * surge);
            if (elapsed % 3 == 0) RewardSounds.cargoRotor(level, match, carrier, .55f + .36f * surge);
        }

        private boolean drop() {
            crate = spawn(level, KillstreakMod.CARE_CRATE.get(), ground.add(0, DROP_HEIGHT, 0),
                    CarePackageEntity.Stage.FALLING, route.yaw());
            if (crate == null) return false;
            if (scheduled()) crate.restrictToSurvivors();
            carrier.stage(CarePackageEntity.Stage.DEPARTING);
            RewardSounds.matchSound(level, match, crate.position(), "strike_drop", .42f, .84f);
            play(level, match, crate.position(), SoundEvents.CHAIN_BREAK, .7f, 1.15f);
            return true;
        }

        private void fall(int elapsed) {
            float t = (elapsed - RELEASE) / (float) (TOUCHDOWN - RELEASE);
            if (elapsed == TOUCHDOWN) {
                crate.pose(ground, route.yaw(), 0, 0);
                crate.stage(CarePackageEntity.Stage.LANDED);
                RewardSounds.matchSound(level, match, ground, "impact_medium", .62f, .73f);
                play(level, match, ground, SoundEvents.BARREL_OPEN, .55f, .65f);
                for (ServerPlayer listener : level.players()) {
                    if (RewardSounds.inMatch(listener, match)) level.sendParticles(listener, ParticleTypes.POOF,
                            false, ground.x, ground.y + .13, ground.z, 18, .52, .04, .52, .065);
                }
                return;
            }
            double height = DROP_HEIGHT * (1 - Math.pow(t, 2.35));
            double drift = .37 * Math.sin(Math.PI * t) * Math.sin(t * 5);
            Vec3 position = ground.add(route.axis().normalize().scale(drift)).add(0, height, 0);
            float wobble = Mth.sin(t * Mth.PI) * 8;
            crate.pose(position, route.yaw() + wobble * .55f, wobble, wobble * -.65f);
        }

        private void smoke(int elapsed) {
            for (ServerPlayer listener : level.players()) {
                var audience = StreakService.match(listener);
                if (audience == null || !audience.key().equals(match.key()) || listener.distanceToSqr(ground) > 96 * 96) continue;
                StreakNetwork.careSmoke(listener, ground, audience.team().equals(match.team()));
            }
            if (elapsed < TOUCHDOWN && elapsed % 24 == 0) {
                play(level, match, ground, SoundEvents.CAMPFIRE_CRACKLE, .34f, 1.32f);
            }
        }

        boolean canClaim(ServerPlayer player, StreakService.Match current) {
            if (opened >= 0 || crate == null || crate.isRemoved() || !crate.claimable() || player.serverLevel() != level
                    || current == null || !current.key().equals(match.key()) || !StreakService.canPilot(player, current)
                    || scheduled() && !current.survivor()
                    || RewardControlLock.locked(player)) return false;
            Vec3 grip = ground.add(0, .85, 0);
            return player.distanceToSqr(grip) <= CLAIM_RANGE * CLAIM_RANGE
                    && level.clip(new ClipContext(player.getEyePosition(), grip, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, player)).getType() == HitResult.Type.MISS;
        }

        int requiredTicks(ServerPlayer player, StreakService.Match current) {
            if (player.getUUID().equals(owner)) return 20;
            return current.team().equals(match.team()) ? 60 : 100;
        }

        boolean claim(ServerPlayer player, StreakService.Match current, int now) {
            List<StreakRewards.Reward> pool = StreakRewards.ALL.stream().filter(CarePackageService::inPool).toList();
            int total = pool.stream().mapToInt(Delivery::weight).sum();
            if (total == 0) return false;
            int pick = level.random.nextInt(total);
            for (var reward : pool) {
                pick -= weight(reward);
                if (pick >= 0) continue;
                if (!StreakService.grantBonus(player, current, reward.id())) return false;
                opened = now;
                crate.stage(CarePackageEntity.Stage.OPENING);
                play(level, match, ground, SoundEvents.BARREL_OPEN, .75f, .94f);
                player.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, .57f, .91f);
                player.displayClientMessage(Component.translatable("message.cdp_killstreak.care_claimed",
                        Component.translatable("reward." + KillstreakMod.ID + "." + reward.id().getPath())), true);
                return true;
            }
            return false;
        }

        private static int weight(StreakRewards.Reward reward) {
            return Math.max(1, 8 - reward.threshold().getAsInt() / 2);
        }

        private void refund(MinecraftServer server) {
            if (scheduled()) return;
            ServerPlayer player = server.getPlayerList().getPlayer(owner);
            if (player != null && StreakService.refundCarePackage(player, match.key(), sourceSlot)) {
                player.displayClientMessage(Component.translatable("message.cdp_killstreak.care_invalid"), true);
            }
        }

        void cleanUp() {
            if (marker != null) marker.discard();
            if (carrier != null) carrier.discard();
            if (crate != null) crate.discard();
        }
    }

    private record Route(Vec3 axis, float yaw, double entry, double exit) {}
    private record ScheduledRoom(ServerPlayer survivor, StreakService.Match match) {}
}
