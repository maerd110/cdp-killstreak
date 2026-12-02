package com.cdp.killstreak;

import com.cdp.codpattern.app.match.port.ModeRoomReadPort;
import com.cdp.codpattern.app.match.runtime.termination.RoomTerminationService;
import com.mojang.logging.LogUtils;
import com.phasetranscrystal.fpsmatch.core.data.AreaData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntSupplier;

final class UavService {
    private static final int UPDATE_INTERVAL = 5;
    private static final int JAMMED_UPDATE_INTERVAL = 20;
    private static final int ORBIT_TICKS = 360;
    private static final Map<Flight, Patrol> PATROLS = new HashMap<>();
    private static final Map<StreakService.MatchKey, Layout> LAYOUTS = new HashMap<>();
    private static Map<UUID, RadarState> viewers = new HashMap<>();

    private UavService() {}

    private record Team(StreakService.MatchKey match, String name) {}
    private record Flight(Team team, Kind kind) {}
    private record RadarState(Team team, Patrol patrol, boolean jammed) {}
    private record Layout(AABB bounds, List<UavRadarPacket.Point> objectives) {}
    private record Battlefield(Layout layout, Map<String, List<ServerPlayer>> teams) {}

    private enum Kind {
        SCOUT(KillstreakConfig.UAV_SECONDS::get, KillstreakConfig.UAV_HEIGHT::get, KillstreakConfig.UAV_HEALTH::get),
        COUNTER(KillstreakConfig.COUNTER_UAV_SECONDS::get, KillstreakConfig.COUNTER_UAV_HEIGHT::get, KillstreakConfig.COUNTER_UAV_HEALTH::get);

        final IntSupplier seconds;
        final IntSupplier height;
        final IntSupplier health;

        Kind(IntSupplier seconds, IntSupplier height, IntSupplier health) {
            this.seconds = seconds;
            this.height = height;
            this.health = health;
        }
    }

    private static final class Patrol {
        final Team team;
        final ModeRoomReadPort room;
        final UavAircraft aircraft;
        final Vec3 center;
        final double radiusX;
        final double radiusZ;
        final int started;
        final int sweep;
        int expires;
        int scanned;
        int nextScan;
        List<UavRadarPacket.Point> contacts = List.of();

        Patrol(Team team, ModeRoomReadPort room, UavAircraft aircraft,
               Vec3 center, double radiusX, double radiusZ, int orbitOffset, int now, int expires) {
            this.team = team;
            this.room = room;
            this.aircraft = aircraft;
            this.center = center;
            this.radiusX = radiusX;
            this.radiusZ = radiusZ;
            this.started = now - orbitOffset;
            this.sweep = KillstreakConfig.UAV_SWEEP.get() * 20;
            this.expires = expires;
            this.nextScan = now;
        }

        boolean valid(MinecraftServer server, int now) {
            return now < expires && aircraft.isAlive() && room.isStarted() && room.canDealDamage()
                    && RoomTerminationService.get(server).valid(team.match().room(), team.match().generation());
        }

        void advance(int now) {
            double angle = (now - started) * (Math.PI * 2 / ORBIT_TICKS);
            Vec3 next = orbit(center, radiusX, radiusZ, angle);
            var level = aircraft.level();
            if (!level.hasChunkAt(BlockPos.containing(next))) return;
            if (level.noCollision(aircraft, aircraft.getBoundingBox().move(next.subtract(aircraft.position())))) aircraft.follow(next);
        }
    }

    static boolean launch(ServerPlayer pilot, StreakService.Match match, int slot) {
        return launch(pilot, match, Kind.SCOUT);
    }

    static boolean launchCounter(ServerPlayer pilot, StreakService.Match match, int slot) {
        return launch(pilot, match, Kind.COUNTER);
    }

    private static boolean launch(ServerPlayer pilot, StreakService.Match match, Kind kind) {
        Team team = new Team(match.key(), match.team());
        Flight flight = new Flight(team, kind);
        int now = pilot.server.getTickCount();
        int expires = now + 20 * kind.seconds.getAsInt();
        Patrol previous = PATROLS.get(flight);
        if (previous != null && previous.valid(pilot.server, now)) {
            previous.expires = expires;
            return true;
        }
        var level = pilot.serverLevel();
        var bounds = match.room().mapArea().getBlockInclusiveAABB();
        double radiusX = Math.min(20, bounds.getXsize() * 0.33);
        double radiusZ = Math.min(20, bounds.getZsize() * 0.33);
        double x = Mth.clamp(pilot.getX(), bounds.minX + radiusX, bounds.maxX - radiusX);
        double z = Mth.clamp(pilot.getZ(), bounds.minZ + radiusZ, bounds.maxZ - radiusZ);
        double altitude = Math.min(level.getMaxBuildHeight() - 2, pilot.getY() + kind.height.getAsInt());
        Vec3 center = clearOrbit(level, new Vec3(x, altitude, z), radiusX, radiusZ);
        var aircraft = KillstreakMod.UAV.get().create(level);
        if (aircraft == null) return false;
        aircraft.setDurability(kind.health.getAsInt());
        aircraft.setCounter(kind == Kind.COUNTER);
        for (int i = 0; i < 16; i++) {
            int offset = i * ORBIT_TICKS / 16;
            Vec3 start = orbit(center, radiusX, radiusZ, offset * (Math.PI * 2 / ORBIT_TICKS));
            if (!level.hasChunkAt(BlockPos.containing(start))) continue;
            aircraft.moveTo(start.x, start.y, start.z, 0, 0);
            if (!level.noCollision(aircraft, aircraft.getBoundingBox()) || !level.addFreshEntity(aircraft)) continue;
            if (previous != null) previous.aircraft.discard();
            Patrol patrol = new Patrol(team, match.room(), aircraft, center, radiusX, radiusZ, offset, now, expires);
            PATROLS.put(flight, patrol);
            return true;
        }
        return false;
    }

    static boolean canDamage(UavAircraft aircraft, DamageSource source) {
        ServerPlayer attacker = StreakService.playerSource(source.getEntity());
        if (attacker == null || !attacker.isAlive() || attacker.isSpectator() || attacker.level() != aircraft.level()) return false;
        var match = StreakService.match(attacker);
        if (match == null) return false;
        for (Patrol patrol : PATROLS.values()) {
            if (patrol.aircraft == aircraft && patrol.team.match().equals(match.key()) && !patrol.team.name().equals(match.team())) {
                return patrol.valid(attacker.server, attacker.server.getTickCount());
            }
        }
        return false;
    }

    static void tick(MinecraftServer server, int now) {
        PATROLS.values().removeIf(patrol -> {
            if (!patrol.valid(server, now)) {
                patrol.aircraft.discard();
                return true;
            }
            patrol.advance(now);
            return false;
        });
        Map<StreakService.MatchKey, Battlefield> rooms = new HashMap<>();
        for (ServerLevel level : server.getAllLevels()) {
            for (ServerPlayer player : level.players()) {
                var match = StreakService.match(player);
                if (match == null || !match.room().dimensionId().equals(level.dimension().location().toString())) continue;
                var room = rooms.computeIfAbsent(match.key(), key -> new Battlefield(LAYOUTS.computeIfAbsent(key,
                        ignored -> new Layout(match.room().mapArea().getBlockInclusiveAABB(), objectives(match.room()))),
                        new HashMap<>()));
                room.teams().computeIfAbsent(match.team(), team -> new ArrayList<>()).add(player);
            }
        }
        LAYOUTS.keySet().retainAll(rooms.keySet());
        Map<UUID, RadarState> nextViewers = new HashMap<>();
        rooms.forEach((room, field) -> field.teams().forEach((team, players) -> updateRadar(new Team(room, team), field, players, now, nextViewers)));
        for (UUID previous : viewers.keySet()) {
            if (nextViewers.containsKey(previous)) continue;
            var player = server.getPlayerList().getPlayer(previous);
            if (player != null) StreakNetwork.sendRadar(player, UavRadarPacket.CLEAR);
        }
        viewers = nextViewers;
    }

    private static void updateRadar(Team team, Battlefield field, List<ServerPlayer> members,
                                    int now, Map<UUID, RadarState> nextViewers) {
        Patrol patrol = PATROLS.get(new Flight(team, Kind.SCOUT));
        boolean jammed = PATROLS.keySet().stream().anyMatch(flight -> flight.kind() == Kind.COUNTER
                && flight.team().match().equals(team.match()) && !flight.team().name().equals(team.name()));
        boolean scan = patrol != null && now >= patrol.nextScan;
        AABB bounds = field.layout().bounds();
        if (scan) {
            patrol.contacts = field.teams().entrySet().stream().filter(entry -> !entry.getKey().equals(team.name()))
                    .flatMap(entry -> entry.getValue().stream()).filter(player -> inside(player, bounds))
                    .limit(UavRadarPacket.POINT_LIMIT).map(UavService::point).toList();
            patrol.scanned = now;
            patrol.nextScan = now + patrol.sweep;
        }
        // A room snapshot may arrive after the first interference packet on the client.
        boolean publish = jammed ? now % JAMMED_UPDATE_INTERVAL == 0 : scan || now % UPDATE_INTERVAL == 0;
        var state = new RadarState(team, jammed ? null : patrol, jammed);
        var tracked = jammed ? null : SupportService.tracked(team.match(), team.name(), bounds);
        for (ServerPlayer recipient : members) {
            UUID id = recipient.getUUID();
            nextViewers.put(id, state);
            if (!publish && state.equals(viewers.get(id))) continue;
            var dimension = recipient.level().dimension().location();
            if (jammed) {
                StreakNetwork.sendRadar(recipient, UavRadarPacket.jammed(dimension));
                continue;
            }
            var teammates = members.stream().filter(player -> player != recipient && inside(player, bounds))
                    .limit(UavRadarPacket.POINT_LIMIT).map(UavService::point).toList();
            StreakNetwork.sendRadar(recipient, new UavRadarPacket(dimension, false,
                    (float) bounds.minX, (float) bounds.minZ, (float) bounds.getXsize(), (float) bounds.getZsize(),
                    (int) Math.floor(bounds.minY),
                    patrol == null ? 0 : patrol.expires - now, patrol == null ? 0 : now - patrol.scanned,
                    patrol == null ? 0 : patrol.sweep, teammates, patrol == null ? List.of() : patrol.contacts, field.layout().objectives(), tracked));
        }
    }

    static void stop() {
        PATROLS.values().forEach(patrol -> patrol.aircraft.discard());
        PATROLS.clear();
        LAYOUTS.clear();
        viewers.clear();
    }

    private static UavRadarPacket.Point point(ServerPlayer player) {
        return new UavRadarPacket.Point((float) player.getX(), (float) player.getZ(), player.getYRot());
    }

    private static boolean inside(ServerPlayer player, AABB bounds) {
        return player.isAlive() && !player.isSpectator() && bounds.contains(player.position());
    }

    private static Vec3 orbit(Vec3 center, double radiusX, double radiusZ, double angle) {
        return center.add(radiusX * Math.cos(angle), 0, radiusZ * Math.sin(angle));
    }

    private static Vec3 clearOrbit(ServerLevel level, Vec3 center, double radiusX, double radiusZ) {
        double altitude = center.y;
        for (int step = 0; step < ORBIT_TICKS; step += 2) {
            BlockPos column = BlockPos.containing(orbit(center, radiusX, radiusZ, step * (Math.PI * 2 / ORBIT_TICKS)));
            if (!level.hasChunkAt(column)) continue;
            altitude = Math.max(altitude, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    column.getX(), column.getZ()) + 3);
        }
        return new Vec3(center.x, Math.min(level.getMaxBuildHeight() - 2, altitude), center.z);
    }

    private static List<UavRadarPacket.Point> objectives(ModeRoomReadPort room) {
        // Control versions before the UAV already expose both deployed zones in their objective packet.
        if (!"control".equals(room.gameType())) return List.of();
        try {
            var snapshot = room.getClass().getDeclaredMethod("objectives");
            snapshot.setAccessible(true);
            Object zones = snapshot.invoke(room);
            var points = new ArrayList<UavRadarPacket.Point>(2);
            for (String key : List.of("a", "b")) {
                var accessor = zones.getClass().getDeclaredMethod(key);
                accessor.setAccessible(true);
                var center = ((AreaData) accessor.invoke(zones)).getBlockInclusiveAABB().getCenter();
                points.add(new UavRadarPacket.Point((float) center.x, (float) center.z));
            }
            return List.copyOf(points);
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            LogUtils.getLogger().debug("Control objectives are unavailable for UAV radar in {}", room.roomId(), unavailable);
            return List.of();
        }
    }
}
