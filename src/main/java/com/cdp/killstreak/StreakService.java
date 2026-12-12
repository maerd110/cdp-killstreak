package com.cdp.killstreak;

import com.cdp.codpattern.app.match.BuiltInGameModes;
import com.cdp.codpattern.app.match.model.RoomId;
import com.cdp.codpattern.app.match.port.ModeRoomReadPort;
import com.cdp.codpattern.app.match.runtime.termination.RoomTerminationService;
import com.cdp.codpattern.compat.fpsmatch.FpsMatchGatewayProvider;
import com.cdp.codpattern.config.backpack.BackpackConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = KillstreakMod.ID)
public final class StreakService {
    private static final int MISSILE_ARM_TICKS = 160;
    static final int GUNSHIP_TAIL_TICKS = 18;
    static final int GUNSHIP_TRACK_TICKS = 80;
    static final int GUNSHIP_FLYBY_TICKS = GUNSHIP_TAIL_TICKS + GUNSHIP_TRACK_TICKS;
    static final int GUNSHIP_CONSOLE_TICKS = 62;
    static final int GUNSHIP_INTRO_TICKS = GUNSHIP_FLYBY_TICKS + GUNSHIP_CONSOLE_TICKS + 6;
    private static final int ATTACK_SHOT_INTERVAL = 4;
    private static final Map<UUID, PlayerState> PLAYERS = new HashMap<>();
    private static final Map<UUID, Flight> FLIGHTS = new HashMap<>();
    private static final Map<UUID, Deployment> DEPLOYMENTS = new HashMap<>();
    private static final Set<UUID> GUIDE_AIM = new HashSet<>();
    private static final Map<UUID, Integer> MARKER_THROWS = new HashMap<>();
    private static final List<Elimination> ELIMINATIONS = new ArrayList<>();
    private static final ThreadLocal<OwnBlast> OWN_BLAST = new ThreadLocal<>();

    private StreakService() {}

    record MatchKey(RoomId room, UUID generation) {}
    record Match(ModeRoomReadPort room, MatchKey key, String team) {
        boolean infection() { return "infected".equals(room.gameType()); }
        boolean survivor() { return infection() && "survivors".equals(team); }
        boolean canUseRewards() { return !infection() || survivor(); }
    }
    private record Deployment(ServerPlayer owner, MatchKey match, StreakRewards.Reward reward, int slot,
                              int hotbarSlot, Item heldItem, int activateAt, int guideRequest) {
        boolean switchedItem() {
            return owner.getInventory().selected != hotbarSlot || owner.getMainHandItem().getItem() != heldItem;
        }
    }

    private static final class PlayerState {
        final MatchKey match;
        final Set<ResourceLocation> earned = new HashSet<>();
        final Set<ResourceLocation> available = new HashSet<>();
        BackpackConfig.Backpack backpack;
        List<String> slots = BackpackRewards.EMPTY;
        ResourceLocation bonus;
        boolean canClaimInfectionDrop;
        int streak;
        int cycleLimit;
        StreakNetwork.View lastView;

        PlayerState(MatchKey match) {
            this.match = match;
        }

        void resetLife() {
            streak = 0;
            cycleLimit = 0;
            earned.clear();
        }
    }

    private static final class Flight {
        ServerPlayer owner;
        final MatchKey match;
        final String team;
        final Mob aircraft;
        final int slot;
        final AABB bounds;
        final int range;
        final double damage;
        final double radius;
        int expires;
        RemotePhase phase;
        float speed;
        int inputTick;
        int nextShot;
        int ammo;
        Vec3 cruiseVelocity = Vec3.ZERO;
        StreakNetwork.PilotInput input;
        SupportService.Orbit orbit;
        final int[] cannonAmmo;
        final int[] cannonNext;
        int cannon;
        int switchReady;
        RoverAutopilot autopilot;
        boolean pilotDown;
        Vec3 controlOrigin;

        Flight(ServerPlayer owner, Match match, Mob aircraft, int slot, AABB bounds, int now) {
            this.owner = owner;
            this.match = match.key();
            this.team = match.team();
            this.controlOrigin = owner.position();
            this.aircraft = aircraft;
            this.slot = slot;
            this.bounds = bounds;
            range = Math.min(64, Math.max(16, (owner.server.getPlayerList().getViewDistance() - 1) * 16));
            boolean missile = aircraft instanceof AirToGroundMissile;
            boolean rover = aircraft instanceof BombDrone drone && drone.rover();
            boolean armedDrone = aircraft instanceof BombDrone drone && drone.armed();
            boolean gunship = aircraft instanceof SupportAircraft;
            phase = gunship ? RemotePhase.GUNSHIP : missile ? RemotePhase.ARMED : rover ? RemotePhase.ROVER : armedDrone ? RemotePhase.ATTACK_DRONE : RemotePhase.DRONE;
            expires = now + (gunship ? 20 * KillstreakConfig.GUNSHIP_SECONDS.get() + GUNSHIP_INTRO_TICKS : missile ? MISSILE_ARM_TICKS
                    : 20 * (rover ? KillstreakConfig.ROVER_SECONDS.get() : armedDrone ? KillstreakConfig.ATTACK_SECONDS.get() : KillstreakConfig.DRONE_SECONDS.get()));
            damage = missile ? KillstreakConfig.MISSILE_DAMAGE.get()
                    : rover ? KillstreakConfig.ROVER_DAMAGE.get() : armedDrone ? KillstreakConfig.ATTACK_DAMAGE.get() : KillstreakConfig.DRONE_DAMAGE.get();
            radius = missile ? KillstreakConfig.MISSILE_RADIUS.get() : KillstreakConfig.DRONE_RADIUS.get();
            ammo = rover ? KillstreakConfig.ROVER_AMMO.get() : armedDrone ? KillstreakConfig.ATTACK_AMMO.get() : 0;
            var cannons = SupportService.Cannon.values();
            cannonAmmo = gunship ? java.util.Arrays.stream(cannons).mapToInt(gun -> gun.capacity).toArray() : null;
            cannonNext = gunship ? new int[cannons.length] : null;
            if (missile) cruiseVelocity = MissileMotion.cruiseVelocity(aircraft.getYRot());
            inputTick = now;
            input = new StreakNetwork.PilotInput(0, 0, aircraft.getYRot(), aircraft.getXRot());
        }
    }

    private record Elimination(LivingDeathEvent event, ServerPlayer victim, ServerPlayer killer, MatchKey match) {}

    private record OwnBlast(ServerPlayer target, DamageSource source) {}

    static void hurtByOwnBlast(ServerPlayer player, DamageSource source, float amount) {
        OwnBlast previous = OWN_BLAST.get();
        OWN_BLAST.set(new OwnBlast(player, source));
        try {
            player.hurt(source, amount);
        } finally {
            if (previous == null) OWN_BLAST.remove();
            else OWN_BLAST.set(previous);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer victim) || victim.isSpectator()) return;
        Match victimMatch = match(victim);
        if (victimMatch == null || !victimMatch.room().canDealDamage()) return;
        ServerPlayer killer = playerSource(event.getSource().getEntity());
        if (killer == null) killer = playerSource(event.getSource().getDirectEntity());
        if (killer == null) killer = playerSource(victim.getKillCredit());
        if (killer == null) killer = playerSource(victim.getLastHurtByMob());
        OwnBlast blast = OWN_BLAST.get();
        boolean self = blast != null && blast.target() == victim && blast.source() == event.getSource();
        boolean reward = self || rewardDamage(event.getSource().getDirectEntity());
        if (reward || killer == null || killer.isSpectator()
                || !opponents(victimMatch, match(killer))) killer = null;
        // These modes accept an elimination by canceling vanilla death and moving the victim to spectator.
        ELIMINATIONS.add(new Elimination(event, victim, killer, victimMatch.key()));
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onHurt(LivingHurtEvent event) {
        if (event.getAmount() <= 0 && event.getSource().getDirectEntity() != null
                && event.getSource().getDirectEntity().getPersistentData().getBoolean(AircraftWeapons.REWARD_ROUND)) {
            event.setCanceled(true);
            return;
        }
        if (event.getEntity().level().isClientSide || rewardDamage(event.getSource().getDirectEntity())) return;
        ServerPlayer attacker = playerSource(event.getSource().getEntity());
        if (RewardControlLock.locked(attacker)) event.setCanceled(true);
    }

    private static boolean rewardDamage(Entity entity) {
        return entity instanceof BombDrone || entity instanceof AirToGroundMissile
                || entity instanceof SupportAircraft || entity instanceof SupportService.BarrageMarker
                || entity != null && entity.getPersistentData().getBoolean(AircraftWeapons.REWARD_ROUND);
    }

    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = event.getServer();
        AircraftWeapons.tickGunshipRounds(event.getServer());
        List<Elimination> events = List.copyOf(ELIMINATIONS);
        ELIMINATIONS.clear();
        for (Elimination elimination : events) acceptElimination(elimination);
        int now = server.getTickCount();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) tickPlayer(player, now);
        SupportService.tick(server, now);
        UavService.tick(server, now);
        CarePackageService.tick(server, now);
    }

    private static void acceptElimination(Elimination elimination) {
        ServerPlayer victim = elimination.victim();
        if (elimination.event().isCanceled() ? !victim.isSpectator() : victim.isAlive()) return;
        PlayerState victimState = PLAYERS.get(victim.getUUID());
        if (victimState != null && victimState.match.equals(elimination.match())) victimState.resetLife();
        stopDeployment(victim, true);
        Flight flight = FLIGHTS.get(victim.getUUID());
        if (flight != null && flight.match.equals(elimination.match())) {
            flight.pilotDown = true;
            if (flight.phase.groundControl()) startRoverAutopilot(flight);
        }
        ServerPlayer killer = elimination.killer();
        if (killer == null) return;
        Match current = match(killer);
        if (current == null || current.infection() || !current.key().equals(elimination.match())) return;
        PlayerState state = stateFor(killer, current);
        refreshSlots(killer, state, current);
        int previousStreak = state.streak;
        state.streak++;
        grantRewards(state);
        if (previousStreak < state.cycleLimit && state.streak >= state.cycleLimit) state.resetLife();
    }

    static void rewardConfigChanged() {
        for (PlayerState state : PLAYERS.values()) {
            for (var reward : StreakRewards.ALL) {
                if (reward.enabled()) continue;
                state.earned.remove(reward.id());
                state.available.remove(reward.id());
                if (reward.id().equals(state.bonus)) state.bonus = null;
            }
            state.slots = BackpackRewards.slots(state.backpack);
            grantRewards(state);
        }
    }

    private static void grantRewards(PlayerState state) {
        for (String id : state.slots) {
            var reward = StreakRewards.byId(id).orElse(null);
            if (reward == null || !reward.enabled()) continue;
            int threshold = reward.threshold().getAsInt();
            // Replacing a loadout may raise the active cycle's goal. It cannot lower it.
            if (state.streak > 0) state.cycleLimit = Math.max(state.cycleLimit, threshold);
            if (state.streak >= threshold && state.earned.add(reward.id())) state.available.add(reward.id());
        }
    }

    public static void backpackApplied(ServerPlayer player) {
        Match current = match(player);
        if (current == null || current.infection()) return;
        refreshSlots(player, stateFor(player, current), current);
    }

    private static void refreshSlots(ServerPlayer player, PlayerState state, Match current) {
        if (current.infection()) return;
        // Some modes save a player's selection now and issue the equipment on the next spawn.
        state.backpack = BackpackRewards.selected(player);
        List<String> updated = BackpackRewards.slots(state.backpack);
        if (updated.equals(state.slots)) return;
        state.slots = updated;
        grantRewards(state);
    }

    private static String rewardId(PlayerState state, int slot) {
        if (slot == CarePackageService.BONUS_SLOT) return state.bonus == null ? "" : state.bonus.toString();
        return slot >= 0 && slot < state.slots.size() ? state.slots.get(slot) : "";
    }

    private static boolean available(PlayerState state, StreakRewards.Reward reward, int slot) {
        return reward.id().toString().equals(rewardId(state, slot))
                && (slot == CarePackageService.BONUS_SLOT || state.available.contains(reward.id()));
    }

    static boolean hasBonusSpace(ServerPlayer player, Match match) {
        return match != null && stateFor(player, match).bonus == null;
    }

    static boolean grantBonus(ServerPlayer player, Match match, ResourceLocation reward) {
        var state = stateFor(player, match);
        if (state.bonus != null) return false;
        state.bonus = reward;
        sendView(player, state, FLIGHTS.get(player.getUUID()), player.server.getTickCount());
        return true;
    }

    static boolean refundCarePackage(ServerPlayer player, MatchKey delivery, int slot) {
        var state = PLAYERS.get(player.getUUID());
        if (state == null || !state.match.equals(delivery) || slot == CarePackageService.BONUS_SLOT
                || !StreakRewards.CARE_PACKAGE.enabled()) return false;
        state.available.add(StreakRewards.CARE_PACKAGE.id());
        return true;
    }

    private static void tickPlayer(ServerPlayer player, int now) {
        Match current = match(player);
        if (current == null) {
            if (PLAYERS.remove(player.getUUID()) != null) StreakNetwork.send(player, StreakNetwork.View.CLEAR);
            stopDeployment(player, true);
            stopFlight(player);
            CarePackageService.clearClaim(player);
            return;
        }
        PlayerState state = stateFor(player, current);
        if (!current.canUseRewards()) {
            state.bonus = null;
            CarePackageService.clearClaim(player);
        }
        if (player.isSpectator() || !current.room().canDealDamage()) state.resetLife();
        refreshSlots(player, state, current);
        finishDeployment(player, state, current, now);
        Flight flight = FLIGHTS.get(player.getUUID());
        boolean changedOwner = flight != null && flight.owner != player;
        if (changedOwner) {
            RewardControlLock.release(flight.owner);
            flight.owner = player;
            if (flight.phase != RemotePhase.ROVER_AUTO) RewardControlLock.acquire(player, true);
            state.lastView = null;
        }
        if (flight != null && !advanceFlight(player, current, flight, now)) {
            stopFlight(player);
            flight = null;
        }
        sendView(player, state, flight, now);
        if (changedOwner && flight != null && flight.phase != RemotePhase.ROVER_AUTO) sendFlightFrame(flight, true);
    }

    private static boolean advanceFlight(ServerPlayer player, Match current, Flight flight, int now) {
        if (!validFlight(player, current, flight, now)) return false;
        if (normalPilot(player) && !(flight.pilotDown && flight.phase == RemotePhase.ROVER_AUTO)) {
            flight.pilotDown = false;
            if (flight.aircraft.distanceToSqr(player) <= flight.range * flight.range) {
                flight.controlOrigin = player.position();
            }
        }
        var input = now - flight.inputTick <= 4 ? flight.input : flight.input.stationary();
        if (flight.aircraft instanceof BombDrone drone) {
            if (flight.phase == RemotePhase.ROVER_AUTO) {
                var drive = flight.autopilot.drive(drone, current, flight.bounds, flight.controlOrigin, flight.range, now);
                moveDrone(flight, drone, current, drive.input(), now);
                if (flight.autopilot.aim(drone, drive) && fireDrone(current, flight, drive.input(), now)) {
                    flight.autopilot.shotFired();
                }
                return true;
            } else {
                moveDrone(flight, drone, current, input, now);
                if (flight.phase.groundControl()) {
                    drone.followSight(input);
                    flight.speed = (float) drone.pilotVelocity().horizontalDistance();
                }
                if (flight.phase.burstWeapon() && input.firing()) fireDrone(current, flight, input, now);
            }
        } else if (flight.aircraft instanceof SupportAircraft craft) {
            Vec3 next = flight.orbit.position(now);
            if (!craft.level().hasChunkAt(BlockPos.containing(next))) return false;
            flight.speed = (float) next.distanceTo(craft.position());
            flight.cruiseVelocity = next.subtract(craft.position());
            craft.fly(next);
            if (input.firing()) fireGunship(current, flight, input, now);
        } else if (flight.phase == RemotePhase.ARMED) {
            var missile = (AirToGroundMissile) flight.aircraft;
            Vec3 next = MissileMotion.cruise(missile, missile.position(), flight.cruiseVelocity, flight.bounds);
            flight.speed = (float) next.distanceTo(missile.position());
            missile.fly(next, input);
        } else if (flight.phase.movingMissile() && !moveMissile(current, flight, (AirToGroundMissile) flight.aircraft, input)) {
            return false;
        }
        sendFlightFrame(flight, false);
        if (flight.phase.trackingTargets()) sendMissileTargets(current, flight);
        return true;
    }

    private static void moveDrone(Flight flight, BombDrone drone, Match match, StreakNetwork.PilotInput input, int now) {
        float before = drone.getYRot();
        drone.pilot(input, flight.bounds, flight.controlOrigin, flight.range);
        if (now % 5 == 0) {
            float activity = (float) drone.pilotVelocity().length();
            if (drone.rover()) activity = Math.max(activity, Math.abs(Mth.wrapDegrees(drone.getYRot() - before)) * .009f);
            RewardSounds.vehicleFeed(flight.owner, match, drone, activity);
        }
    }

    private static PlayerState stateFor(ServerPlayer player, Match match) {
        UUID id = player.getUUID();
        PlayerState state = PLAYERS.get(id);
        if (state == null || !state.match.equals(match.key())) {
            stopDeployment(player, true);
            stopFlight(player);
            state = new PlayerState(match.key());
            refreshSlots(player, state, match);
            PLAYERS.put(id, state);
        }
        state.canClaimInfectionDrop = match.survivor() && activeMatch(player, match);
        return state;
    }

    private static void sendView(ServerPlayer player, PlayerState state, Flight flight, int now) {
        List<StreakNetwork.RewardView> rewards = new ArrayList<>();
        for (int slot = 0; slot < state.slots.size(); slot++) {
            var reward = StreakRewards.byId(state.slots.get(slot)).orElse(null);
            if (reward == null) continue;
            boolean available = state.available.contains(reward.id());
            rewards.add(new StreakNetwork.RewardView(slot, reward.id(), reward.threshold().getAsInt(), available,
                    !available && state.earned.contains(reward.id())));
        }
        if (state.bonus != null) {
            rewards.add(new StreakNetwork.RewardView(CarePackageService.BONUS_SLOT, state.bonus, 0, true, false));
        }
        int entityId = flight == null ? -1 : flight.aircraft.getId();
        int seconds = flight == null ? 0 : (flight.expires - now + 19) / 20;
        boolean gunship = flight != null && flight.phase == RemotePhase.GUNSHIP;
        if (gunship) seconds = Math.min(seconds, KillstreakConfig.GUNSHIP_SECONDS.get());
        var view = new StreakNetwork.View(state.streak, entityId, seconds, flight == null ? -1 : flight.slot,
                flight == null ? RemotePhase.NONE : flight.phase, rewards,
                flight == null ? 0 : gunship ? flight.cannonAmmo[flight.cannon] : flight.ammo,
                flight == null ? 0 : flight.cannon,
                gunship ? Math.max(0, Math.max(flight.switchReady, flight.cannonNext[flight.cannon]) - now) : 0,
                gunship ? new StreakNetwork.CannonRounds(flight.cannonAmmo[0], flight.cannonAmmo[1], flight.cannonAmmo[2])
                        : StreakNetwork.CannonRounds.EMPTY, state.canClaimInfectionDrop,
                state.canClaimInfectionDrop ? CarePackageService.secondsUntilInfectionDrop(state.match, now) : 0);
        if (view.equals(state.lastView)) return;
        StreakNetwork.send(player, view);
        state.lastView = view;
    }

    private static void sendFlightFrame(Flight flight, boolean initial) {
        StreakNetwork.sendFlight(flight.owner, new StreakNetwork.FlightFrame(flight.aircraft.getId(), flight.input.sequence(),
                flight.aircraft.position(), flight.controlOrigin, initial ? flight.bounds : null, flight.range, flight.speed,
                flight.aircraft instanceof BombDrone drone ? drone.pilotVelocity() : flight.cruiseVelocity, flight.aircraft.getYRot()));
    }

    static void use(ServerPlayer player, int slot, int guideRequest) {
        if (guideRequest < 0) return;
        if (!tryUse(player, slot, guideRequest) && guideRequest > 0) {
            StreakNetwork.sendCallIn(player, StreakRewards.MORTAR.id(), 0, guideRequest);
        }
    }

    private static boolean tryUse(ServerPlayer player, int slot, int guideRequest) {
        Match current = match(player);
        if (current == null || !canPilot(player, current) || RewardControlLock.locked(player)) return false;
        int now = player.server.getTickCount();
        PlayerState state = PLAYERS.get(player.getUUID());
        Flight flight = FLIGHTS.get(player.getUUID());
        if (flight != null) {
            if (guideRequest == 0 && state != null && flight.phase == RemotePhase.ROVER_AUTO && slot == flight.slot
                    && now >= flight.switchReady && validFlight(player, current, flight, now)) {
                boolean inRange = flight.aircraft.distanceToSqr(player) <= flight.range * flight.range;
                if (!inRange && !flight.pilotDown) {
                    player.displayClientMessage(Component.translatable("message.cdp_killstreak.rover_range"), true);
                    return false;
                }
                flight.phase = RemotePhase.ROVER;
                flight.cannon = 0;
                flight.autopilot = null;
                flight.pilotDown = false;
                if (inRange) flight.controlOrigin = player.position();
                flight.switchReady = now + 7;
                var rover = (BombDrone) flight.aircraft;
                flight.input = new StreakNetwork.PilotInput(0, 0, rover.turretYaw(), rover.turretPitch());
                flight.inputTick = now;
                flight.inputTick = now;
                RewardControlLock.acquire(player, true);
                sendView(player, state, flight, now);
                sendFlightFrame(flight, true);
                return true;
            }
            return false;
        }
        if (state == null || !state.match.equals(current.key())) return false;
        refreshSlots(player, state, current);
        var reward = StreakRewards.byId(rewardId(state, slot)).orElse(null);
        if (reward == null || !reward.enabled() || !available(state, reward, slot)) return false;
        if (reward == StreakRewards.CARE_PACKAGE && !CarePackageService.available()) return false;
        if ((reward.presentation() == RewardPresentation.GUIDE) != (guideRequest > 0)) return false;
        RewardControlLock.acquire(player, reward.presentation().locksMovement);
        int ready = reward.presentation().ticks;
        DEPLOYMENTS.put(player.getUUID(), new Deployment(player, current.key(), reward, slot,
                player.getInventory().selected, player.getMainHandItem().getItem(), now + ready, guideRequest));
        StreakNetwork.sendCallIn(player, reward.id(), ready, guideRequest);
        return true;
    }

    private static void finishDeployment(ServerPlayer player, PlayerState state, Match current, int now) {
        var deployment = DEPLOYMENTS.get(player.getUUID());
        if (deployment == null) return;
        var reward = deployment.reward();
        int slot = deployment.slot();
        if (!deployment.match().equals(current.key()) || !canPilot(player, current) || !reward.enabled()
                || !available(state, reward, slot)) {
            stopDeployment(player, true);
            return;
        }
        if (reward.presentation() == RewardPresentation.GUIDE) {
            if (deployment.switchedItem()) stopDeployment(player, true);
            return;
        }
        if (reward.presentation() == RewardPresentation.MARKER) {
            Integer release = MARKER_THROWS.get(player.getUUID());
            if (deployment.switchedItem() || now >= deployment.activateAt() + 240) stopDeployment(player, true);
            else if (release != null && now >= release) activateDeployment(player, state, current, now, deployment);
            return;
        }
        if (now < deployment.activateAt()) return;
        activateDeployment(player, state, current, now, deployment);
    }

    private static void activateDeployment(ServerPlayer player, PlayerState state, Match current, int now, Deployment deployment) {
        var reward = deployment.reward();
        int slot = deployment.slot();
        boolean guide = reward.presentation() == RewardPresentation.GUIDE;
        if (!guide) stopDeployment(player, true);
        if (reward.activation().activate(player, current, slot)) {
            if (guide) stopDeployment(player, true);
            if (slot == CarePackageService.BONUS_SLOT) state.bonus = null;
            else state.available.remove(reward.id());
            Flight flight = FLIGHTS.get(player.getUUID());
            sendView(player, state, flight, now);
            if (flight != null) sendFlightFrame(flight, true);
            for (ServerPlayer listener : player.server.getPlayerList().getPlayers()) {
                Match audience = match(listener);
                if (audience != null && audience.key().equals(current.key())) {
                    StreakNetwork.announce(listener, reward.id(), audience.team().equals(current.team()), player.getGameProfile().getName());
                }
            }
        } else player.displayClientMessage(Component.translatable(reward == StreakRewards.CARE_PACKAGE
                ? "message.cdp_killstreak.care_invalid" : guide ? "message.cdp_killstreak.guide_invalid"
                : reward.presentation().locksMovement ? "message.cdp_killstreak.blocked" : "message.cdp_killstreak.uav_blocked"), true);
    }

    private static void stopDeployment(ServerPlayer player, boolean notify) {
        var deployment = DEPLOYMENTS.remove(player.getUUID());
        GUIDE_AIM.remove(player.getUUID());
        MARKER_THROWS.remove(player.getUUID());
        if (deployment == null) return;
        RewardControlLock.release(deployment.owner());
        if (notify) StreakNetwork.sendCallIn(player, deployment.reward().id(), 0, deployment.guideRequest());
    }

    static void primary(ServerPlayer player, RemotePhase expected) {
        if (expected == RemotePhase.MARKER) {
            var deployment = activeMarker(player);
            var current = match(player);
            int now = player.server.getTickCount();
            if (deployment != null && current != null && deployment.match().equals(current.key())
                    && canPilot(player, current) && !deployment.switchedItem() && now >= deployment.activateAt()
                    && MARKER_THROWS.putIfAbsent(player.getUUID(), now + 5) == null) {
                StreakNetwork.careMotion(player);
            }
            return;
        }
        if (expected == RemotePhase.GUIDE) {
            confirmGuide(player);
            return;
        }
        Flight flight = FLIGHTS.get(player.getUUID());
        if (flight == null || flight.phase != expected) return;
        int now = player.server.getTickCount();
        Match current = match(player);
        if (current == null || !validFlight(player, current, flight, now)) return;
        if (flight.phase == RemotePhase.DRONE) {
            detonate(current, flight, flight.aircraft.getBoundingBox().getCenter());
            return;
        }
        if (flight.phase.burstWeapon()) {
            if (flight.cannon == 0) fireDrone(current, flight, flight.input, now);
            return;
        }
        if (flight.phase == RemotePhase.GUNSHIP) {
            fireGunship(current, flight, flight.input, now);
            return;
        }
        if (flight.phase == RemotePhase.ARMED) {
            flight.phase = RemotePhase.DIVING;
            flight.speed = 0;
            flight.cruiseVelocity = Vec3.ZERO;
            flight.expires = now + 20 * KillstreakConfig.MISSILE_SECONDS.get();
        } else if (flight.phase == RemotePhase.DIVING) flight.phase = RemotePhase.BOOSTED;
        else return;
        boolean boost = flight.phase == RemotePhase.BOOSTED;
        ((AirToGroundMissile) flight.aircraft).engineStage(boost);
        RewardSounds.missile(player, flight.aircraft.position(), boost);
        PlayerState state = PLAYERS.get(player.getUUID());
        if (state != null) sendView(player, state, flight, now);
    }

    private static Deployment activeGuide(ServerPlayer player) {
        var deployment = DEPLOYMENTS.get(player.getUUID());
        return deployment != null && deployment.owner() == player && deployment.reward().presentation() == RewardPresentation.GUIDE
                ? deployment : null;
    }

    private static Deployment activeMarker(ServerPlayer player) {
        var deployment = DEPLOYMENTS.get(player.getUUID());
        return deployment != null && deployment.owner() == player && deployment.reward() == StreakRewards.CARE_PACKAGE
                ? deployment : null;
    }

    static void stowMarker(ServerPlayer player) {
        if (activeMarker(player) != null && !MARKER_THROWS.containsKey(player.getUUID())) stopDeployment(player, true);
    }

    static void stowGuide(ServerPlayer player) {
        if (activeGuide(player) != null) stopDeployment(player, true);
    }

    private static void confirmGuide(ServerPlayer player) {
        var deployment = activeGuide(player);
        if (deployment == null) return;
        if (deployment.switchedItem()) {
            stopDeployment(player, true);
            return;
        }
        var state = PLAYERS.get(player.getUUID());
        var current = match(player);
        int now = player.server.getTickCount();
        if (!GUIDE_AIM.contains(player.getUUID()) || state == null || current == null || !current.key().equals(deployment.match())
                || !canPilot(player, current) || now < deployment.activateAt()
                || !deployment.reward().enabled()
                || !available(state, deployment.reward(), deployment.slot())) return;
        activateDeployment(player, state, current, now, deployment);
    }

    static void aimGuide(ServerPlayer player, boolean held) {
        if (held && activeGuide(player) != null) GUIDE_AIM.add(player.getUUID());
        else GUIDE_AIM.remove(player.getUUID());
    }

    static void cycleCannon(ServerPlayer player) {
        Flight flight = FLIGHTS.get(player.getUUID());
        Match current = match(player);
        int now = player.server.getTickCount();
        if (flight == null || current == null || !validFlight(player, current, flight, now) || now < flight.switchReady) return;
        if (flight.phase.groundControl()) {
            startRoverAutopilot(flight);
        } else if (flight.phase == RemotePhase.GUNSHIP && now >= flight.orbit.start() + GUNSHIP_INTRO_TICKS) {
            flight.cannon = (flight.cannon + 1) % flight.cannonAmmo.length;
        } else return;
        flight.switchReady = now + 7;
        var state = PLAYERS.get(player.getUUID());
        if (state != null) sendView(player, state, flight, now);
    }

    private static void startRoverAutopilot(Flight flight) {
        flight.phase = RemotePhase.ROVER_AUTO;
        flight.cannon = 1;
        flight.autopilot = new RoverAutopilot();
        RewardControlLock.release(flight.owner);
    }

    private static void fireGunship(Match current, Flight flight, StreakNetwork.PilotInput input, int now) {
        int index = flight.cannon;
        if (now < flight.orbit.start() + GUNSHIP_INTRO_TICKS || now < flight.switchReady || now < flight.cannonNext[index]
                || flight.cannonAmmo[index] <= 0) return;
        var cannon = SupportService.Cannon.values()[index];
        if (!SupportService.gunshipShot(flight.owner, current, (SupportAircraft) flight.aircraft, input, cannon)) return;
        flight.cannonAmmo[index]--;
        if (flight.cannonAmmo[0] == 0 && flight.cannonAmmo[1] == 0 && flight.cannonAmmo[2] == 0) {
            flight.expires = Math.min(flight.expires, now + 1);
        }
        int bursts = switch (cannon) { case LIGHT -> 30; case MEDIUM -> 6; case HEAVY -> 1; };
        flight.cannonNext[index] = now + (flight.cannonAmmo[index] % bursts == 0 ? cannon.reload : cannon.interval);
    }

    static void input(ServerPlayer player, StreakNetwork.PilotInput input) {
        Flight flight = FLIGHTS.get(player.getUUID());
        if (flight == null || flight.phase == RemotePhase.ROVER_AUTO || input.sequence() <= flight.input.sequence()) return;
        Match current = match(player);
        int now = player.server.getTickCount();
        if (current == null || !validFlight(player, current, flight, now)) return;
        flight.input = input;
        flight.inputTick = now;
    }

    private static boolean fireDrone(Match current, Flight flight, StreakNetwork.PilotInput input, int now) {
        if (flight.ammo <= 0 || now < flight.nextShot || !(flight.aircraft instanceof BombDrone drone)) return false;
        boolean rover = drone.rover();
        float yaw = rover ? drone.turretYaw() : input.yaw();
        float pitch = rover ? drone.turretPitch() : input.pitch();
        Vec3 direction = Vec3.directionFromRotation(pitch, yaw);
        Vec3 from = rover ? RoverMotion.gunPosition(drone.position(), drone.getYRot(), yaw) : drone.getBoundingBox().getCenter();
        var level = flight.owner.serverLevel();
        Vec3 muzzle = from.add(direction.scale(rover ? RoverMotion.MUZZLE_DISTANCE : .55));
        if (rover && !SupportService.clearShot(level, flight.aircraft, from, muzzle)) return false;
        if (!AircraftWeapons.fire(flight.owner, current, flight.aircraft, muzzle, direction, -1, (float) flight.damage, 0)) return false;
        flight.ammo--;
        if (flight.ammo == 0) flight.expires = Math.min(flight.expires, now + 10);
        flight.nextShot = now + ATTACK_SHOT_INTERVAL;
        return true;
    }

    private static void sendMissileTargets(Match current, Flight flight) {
        var level = flight.owner.serverLevel();
        var area = current.room().mapArea().getBlockInclusiveAABB();
        Vec3 from = flight.aircraft.position();
        List<StreakNetwork.Target> targets = new ArrayList<>();
        for (var target : level.players()) {
            Vec3 feet = target.position();
            if (!target.isAlive() || target.isSpectator() || feet.y >= from.y || !area.contains(feet)
                    || !opponents(current, match(target))) continue;
            boolean covered = missileOccluded(flight, from, target.getEyePosition())
                    && missileOccluded(flight, from, target.getBoundingBox().getCenter());
            targets.add(new StreakNetwork.Target(target.getId(), feet, target.getBbWidth(), target.getBbHeight(), covered));
        }
        StreakNetwork.sendTargets(flight.owner, new StreakNetwork.MissileTargets(flight.aircraft.getId(), targets));
    }

    private static boolean missileOccluded(Flight flight, Vec3 from, Vec3 target) {
        return flight.aircraft.level().clip(new ClipContext(from, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                flight.aircraft)).getType() != HitResult.Type.MISS;
    }

    static boolean launchDrone(ServerPlayer player, Match match, int slot) {
        return launchDrone(player, match, slot, KillstreakMod.DRONE.get());
    }

    static boolean launchAttackDrone(ServerPlayer player, Match match, int slot) {
        return launchDrone(player, match, slot, KillstreakMod.ATTACK_DRONE.get());
    }

    static boolean launchRover(ServerPlayer player, Match match, int slot) {
        var level = player.serverLevel();
        var rover = KillstreakMod.ROVER.get().create(level);
        if (rover == null || FLIGHTS.containsKey(player.getUUID())) return false;
        AABB area = match.room().mapArea().getBlockInclusiveAABB();
        Vec3 heading = Vec3.directionFromRotation(0, player.getYRot());
        for (double distance : new double[]{1.6, 1.0, -1.15}) {
            Vec3 column = player.position().add(heading.scale(distance));
            if (!level.hasChunkAt(BlockPos.containing(column))) continue;
            var ground = level.clip(new net.minecraft.world.level.ClipContext(column.add(0, .62, 0),
                    column.add(0, -1.25, 0), net.minecraft.world.level.ClipContext.Block.COLLIDER,
                    net.minecraft.world.level.ClipContext.Fluid.NONE, player));
            if (ground.getType() != HitResult.Type.BLOCK || !area.contains(ground.getLocation())) continue;
            Vec3 feet = ground.getLocation();
            if (!SupportService.clearShot(level, player, player.getEyePosition(), feet.add(0, .43, 0))) continue;
            rover.moveTo(feet.x, feet.y, feet.z, player.getYRot(), 0);
            rover.setTurretAngles(player.getYRot(), 0);
            if (!level.noCollision(rover, rover.getBoundingBox()) || !level.addFreshEntity(rover)) continue;
            setAircraftHealth(rover, KillstreakConfig.ROVER_HEALTH.get());
            RewardControlLock.acquire(player, true);
            FLIGHTS.put(player.getUUID(), new Flight(player, match, rover, slot, area, player.server.getTickCount()));
            return true;
        }
        return false;
    }

    private static boolean launchDrone(ServerPlayer player, Match match, int slot, EntityType<BombDrone> type) {
        if (FLIGHTS.containsKey(player.getUUID())) return false;
        var drone = type.create(player.serverLevel());
        if (drone == null) return false;
        Vec3 eye = player.getEyePosition();
        Vec3 start = eye.add(player.getLookAngle().scale(0.9));
        AABB bounds = match.room().mapArea().getBlockInclusiveAABB();
        drone.moveTo(start.x, start.y, start.z, player.getYRot(), player.getXRot());
        if (!bounds.contains(start) || !player.serverLevel().noCollision(drone, drone.getBoundingBox())) {
            start = eye.add(0, 0.35, 0);
            drone.moveTo(start.x, start.y, start.z, player.getYRot(), player.getXRot());
        }
        if (!bounds.contains(start) || !player.serverLevel().noCollision(drone, drone.getBoundingBox())
                || !player.serverLevel().addFreshEntity(drone)) return false;
        boolean attack = drone.armed();
        setAircraftHealth(drone, (attack ? KillstreakConfig.ATTACK_HEALTH : KillstreakConfig.DRONE_HEALTH).get());
        double ceiling = player.getY() + (attack ? KillstreakConfig.ATTACK_HEIGHT : KillstreakConfig.DRONE_HEIGHT).get();
        bounds = new AABB(bounds.minX, bounds.minY, bounds.minZ, bounds.maxX, Math.min(bounds.maxY, ceiling), bounds.maxZ);
        RewardControlLock.acquire(player, true);
        FLIGHTS.put(player.getUUID(), new Flight(player, match, drone, slot, bounds, player.server.getTickCount()));
        return true;
    }

    static boolean launchMissile(ServerPlayer player, Match match, int slot) {
        if (FLIGHTS.containsKey(player.getUUID())) return false;
        var level = player.serverLevel();
        var missile = KillstreakMod.MISSILE.get().create(level);
        if (missile == null) return false;
        var area = match.room().mapArea().getBlockInclusiveAABB();
        Vec3 center = area.getCenter();
        Vec3 towardCenter = center.subtract(player.getX(), center.y, player.getZ());
        if (towardCenter.horizontalDistanceSqr() > 32 * 32) {
            Vec3 offset = towardCenter.normalize().scale(32);
            center = new Vec3(player.getX() + offset.x, center.y, player.getZ() + offset.z);
        }
        BlockPos column = BlockPos.containing(center);
        if (!level.hasChunkAt(column)) return false;
        double altitude = Math.max(player.getY() + KillstreakConfig.MISSILE_HEIGHT.get(), level.getHeight(
                Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ()) + 12);
        missile.moveTo(center.x, altitude, center.z, player.getYRot(), MissileMotion.START_PITCH);
        if (!level.noCollision(missile, missile.getBoundingBox()) || !level.addFreshEntity(missile)) return false;
        RewardControlLock.acquire(player, true);
        FLIGHTS.put(player.getUUID(), new Flight(player, match, missile, slot, area.inflate(24, 0, 24), player.server.getTickCount()));
        return true;
    }

    static boolean launchGunship(ServerPlayer player, Match match, int slot) {
        if (FLIGHTS.containsKey(player.getUUID())) return false;
        var craft = KillstreakMod.GUNSHIP.get().create(player.serverLevel());
        if (craft == null) return false;
        var orbit = SupportService.orbit(player, match);
        if (!SupportService.spawn(player.serverLevel(), craft, orbit.position(orbit.start()))) return false;
        craft.health(KillstreakConfig.GUNSHIP_HEALTH.get());
        var bounds = match.room().mapArea().getBlockInclusiveAABB();
        var flight = new Flight(player, match, craft, slot, bounds, player.server.getTickCount());
        flight.orbit = orbit;
        RewardControlLock.acquire(player, true);
        FLIGHTS.put(player.getUUID(), flight);
        return true;
    }

    private static boolean moveMissile(Match match, Flight flight, AirToGroundMissile missile, StreakNetwork.PilotInput input) {
        var level = flight.owner.serverLevel();
        flight.speed = MissileMotion.speed(flight.speed, flight.phase);
        Vec3 from = missile.position();
        Vec3 to = MissileMotion.destination(from, input, flight.speed);
        var bounds = flight.bounds;
        if (to.y < Math.max(level.getMinBuildHeight(), bounds.minY - 12) || to.x < bounds.minX || to.x >= bounds.maxX
                || to.z < bounds.minZ || to.z >= bounds.maxZ || !level.hasChunkAt(BlockPos.containing(to))) return false;
        var block = MissileMotion.blockHit(missile, from, to);
        boolean solid = block.getType() == HitResult.Type.BLOCK;
        Vec3 end = solid ? block.getLocation() : to;
        Vec3 impact = null;
        double distance = from.distanceToSqr(end);
        for (var target : level.getEntitiesOfClass(ServerPlayer.class, new AABB(from, end).inflate(1),
                player -> player.isAlive() && !player.isSpectator())) {
            if (!opponents(match, match(target))) continue;
            var intersection = target.getBoundingBox().inflate(0.10).clip(from, end).orElse(null);
            if (intersection == null || from.distanceToSqr(intersection) >= distance) continue;
            impact = intersection;
            distance = from.distanceToSqr(intersection);
        }
        if (solid && impact == null) impact = end.add(Vec3.atLowerCornerOf(block.getDirection().getNormal()).scale(0.04));
        if (impact != null) {
            missile.fly(impact, input);
            detonate(match, flight, impact);
            return false;
        }
        missile.fly(to, input);
        level.sendParticles(ParticleTypes.SMOKE, from.x, from.y, from.z, 2, 0.12, 0.08, 0.12, 0.01);
        return true;
    }

    static boolean canDamageAircraft(Mob drone, DamageSource source) {
        ServerPlayer attacker = playerSource(source.getEntity());
        if (attacker == null || attacker.isSpectator() || !attacker.isAlive()) return false;
        Match attackerMatch = match(attacker);
        for (Flight flight : FLIGHTS.values()) {
            if (flight.aircraft != drone) continue;
            Match ownerMatch = match(flight.owner);
            return ownerMatch != null && ownerMatch.room().canDealDamage() && opponents(ownerMatch, attackerMatch);
        }
        return false;
    }

    static void setAircraftHealth(Mob entity, int value) {
        var health = entity.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH);
        if (health != null) health.setBaseValue(value);
        entity.setHealth(value);
    }

    private static void detonate(Match ownerMatch, Flight flight, Vec3 center) {
        ServerPlayer owner = flight.owner;
        ServerLevel level = owner.serverLevel();
        Mob aircraft = flight.aircraft;
        SupportService.blastDamage(owner, ownerMatch, aircraft, center, flight.radius, (float) flight.damage);
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, center.x, center.y, center.z, 1, 0, 0, 0, 0);
        RewardSounds.impact(level, center, 2);
        stopFlight(owner);
        PlayerState state = PLAYERS.get(owner.getUUID());
        if (state != null) sendView(owner, state, null, owner.server.getTickCount());
    }

    private static void stopFlight(ServerPlayer player) {
        Flight flight = FLIGHTS.remove(player.getUUID());
        if (flight != null) {
            RewardControlLock.release(flight.owner);
            flight.aircraft.discard();
        }
    }

    private static boolean validFlight(ServerPlayer player, Match match, Flight flight, int now) {
        return match.canUseRewards() && flight.owner == player && flight.match.equals(match.key())
                && flight.team.equals(match.team()) && now < flight.expires && flight.aircraft.isAlive()
                && flight.aircraft.level() == player.level() && activeMatch(player, match)
                && (flight.pilotDown || normalPilot(player));
    }

    static boolean canPilot(ServerPlayer player, Match match) {
        return match.canUseRewards() && activeMatch(player, match) && normalPilot(player);
    }

    private static boolean normalPilot(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator() && player.getCamera() == player;
    }

    static boolean activeMatch(ServerPlayer player, Match match) {
        return match.room().canDealDamage()
                && match.room().dimensionId().equals(player.level().dimension().location().toString());
    }

    static boolean opponents(Match first, Match second) {
        return second != null && first.key().equals(second.key()) && !first.team().equals(second.team());
    }

    static Match match(ServerPlayer player) {
        if (player == null) return null;
        ModeRoomReadPort room = FpsMatchGatewayProvider.gateway().findPlayerRoomReadPort(player).orElse(null);
        if (room == null || !room.isStarted() || "ENDED".equals(room.phaseName()) || !supported(room.gameType())
                || !room.containsJoinedPlayer(player.getUUID())) return null;
        String team = room.findTeamNameByPlayer(player).orElse(null);
        if (team == null) return null;
        var termination = RoomTerminationService.get(player.server);
        UUID generation = termination.generation(room.roomId());
        if (!termination.valid(room.roomId(), generation)) return null;
        return new Match(room, new MatchKey(room.roomId(), generation), team);
    }

    private static boolean supported(String type) {
        return "ffa".equals(type) || "control".equals(type) || "hardpoint".equals(type) || "infected".equals(type)
                || BuiltInGameModes.isFrontline(type) || BuiltInGameModes.isTeamDeathMatch(type);
    }

    static ServerPlayer playerSource(Entity entity) {
        if (entity instanceof Projectile projectile) entity = projectile.getOwner();
        return entity instanceof ServerPlayer player ? player : null;
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) StreakNetwork.sendRewardTiers(player, StreakRewards.choices());
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        stopDeployment(player, false);
        stopFlight(player);
        PLAYERS.remove(player.getUUID());
        CarePackageService.clearClaim(player);
    }

    @SubscribeEvent
    public static void onStop(ServerStoppedEvent event) {
        List.copyOf(FLIGHTS.values()).forEach(flight -> stopFlight(flight.owner));
        List.copyOf(DEPLOYMENTS.values()).forEach(deployment -> stopDeployment(deployment.owner(), false));
        PLAYERS.clear();
        ELIMINATIONS.clear();
        UavService.stop();
        SupportService.clear();
        AircraftWeapons.clearGunshipRounds();
        GUIDE_AIM.clear();
        MARKER_THROWS.clear();
        CarePackageService.stop();
    }
}
