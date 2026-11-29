package com.cdp.killstreak;

import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.util.HashMap;
import java.util.Map;

final class RewardSounds {
    static final DeferredRegister<SoundEvent> REGISTER = DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, KillstreakMod.ID);
    private static final Map<String, RegistryObject<SoundEvent>> SOUNDS = new HashMap<>();

    static {
        register("rotor_drone", 44);
        register("rotor_helo", 94);
        register("engine_helo", StreakNetwork.VehicleSoundKind.HELICOPTER.range);
        register("rover_engine", StreakNetwork.VehicleSoundKind.ROVER.range);
        register("rover_wheels", StreakNetwork.VehicleSoundKind.ROVER.range);
        register("helicopter_fire", 225);
        register("engine_plane", 195);
        register("gunship_wind", 16);
        register("gunship_cabin", 16);
        register("gunship_propeller", 16);
        register("gunship_moisture", 16);
        register("gunship_cabin_rattle", 16);
        register("gunship_mount", 16);
        register("gunship_feed", 16);
        register("gunship_breech", 16);
        register("missile_wind", 96);
        register("missile_launch", 166);
        register("missile_boost", 170);
        register("mortar_departure", 100);
        register("mortar_airburst", 95);
        register("strike_flyby", 230);
        register("strike_drop", 200);
        register("strike_impact", 150);
        register("drone_fire", 62);
        register("cannon_light", 220);
        register("cannon_medium", 272);
        register("cannon_heavy", 308);
        register("cannon_light_distant", 512);
        register("cannon_medium_distant", 544);
        register("cannon_heavy_distant", 576);
        register("impact_medium", 95);
        register("impact_heavy", 150);
    }

    private RewardSounds() {}

    private static void register(String name, int range) {
        SOUNDS.put(name, REGISTER.register(name, () -> SoundEvent.createFixedRangeEvent(KillstreakMod.id(name), range)));
    }

    static SoundEvent event(String name) { return SOUNDS.get(name).get(); }

    static void world(ServerLevel level, Vec3 at, String name, float volume, float pitch) {
        level.playSound(null, at.x, at.y, at.z, event(name), SoundSource.PLAYERS, volume, pitch);
    }

    static void matchSound(ServerLevel level, StreakService.Match match, Vec3 at, String name, float volume, float pitch) {
        var sound = event(name);
        double range = sound.getRange(volume);
        var packet = new ClientboundSoundPacket(Holder.direct(sound), SoundSource.PLAYERS,
                at.x, at.y, at.z, volume, pitch, level.random.nextLong());
        for (var listener : level.players()) {
            if (listener.distanceToSqr(at) <= range * range && inMatch(listener, match)) listener.connection.send(packet);
        }
    }

    static boolean inMatch(ServerPlayer listener, StreakService.Match match) {
        var audience = StreakService.match(listener);
        return audience != null && audience.key().equals(match.key());
    }

    static void vehicleFeed(ServerPlayer owner, StreakService.Match match, net.minecraft.world.entity.Entity craft, float activity) {
        var kind = StreakNetwork.VehicleSoundKind.of(craft);
        Vec3 position = craft.position();
        var hostile = new StreakNetwork.RotorFeed(craft.getId(), position, true, kind, activity);
        var allied = new StreakNetwork.RotorFeed(craft.getId(), position, false, kind, activity);
        for (var listener : owner.serverLevel().players()) {
            if (listener != owner && listener.position().subtract(position).horizontalDistanceSqr() > kind.range * kind.range) continue;
            var audience = StreakService.match(listener);
            boolean friendly = listener == owner || audience != null
                    && audience.key().equals(match.key()) && audience.team().equals(match.team());
            StreakNetwork.sendRotor(listener, friendly ? allied : hostile);
        }
    }

    static void cargoRotor(ServerLevel level, StreakService.Match match, CarePackageEntity carrier, float activity) {
        var kind = StreakNetwork.VehicleSoundKind.CARGO;
        var packet = new StreakNetwork.RotorFeed(carrier.getId(), carrier.position(), false, kind, activity);
        for (var listener : level.players()) {
            if (listener.distanceToSqr(carrier) <= kind.range * kind.range && inMatch(listener, match)) {
                StreakNetwork.sendRotor(listener, packet);
            }
        }
    }

    static String cannonSound(int weapon) {
        return switch (weapon) {
            case 0 -> "cannon_light";
            case 1 -> "cannon_medium";
            case 2 -> "cannon_heavy";
            default -> "drone_fire";
        };
    }

    static void fire(ServerPlayer pilot, Vec3 at, int weapon) {
        String sound = cannonSound(weapon);
        float pitch = .96f + pilot.getRandom().nextFloat() * .10f;
        if (weapon >= 0) {
            long seed = pilot.getRandom().nextLong();
            var distant = event(sound + "_distant");
            float volume = switch (weapon) { case 0 -> 1.12f; case 1 -> 1.21f; default -> 1.30f; };
            float range = distant.getRange(volume);
            var report = new ClientboundSoundPacket(Holder.direct(distant), SoundSource.PLAYERS,
                    at.x, at.y, at.z, volume, pitch, seed);
            for (var listener : pilot.serverLevel().players()) {
                if (listener != pilot && listener.distanceToSqr(at) < range * range) listener.connection.send(report);
            }
            return;
        }
        vehicleReport(pilot.serverLevel(), pilot, at, sound, 1.4f, pitch);
    }

    static void vehicleReport(ServerLevel level, ServerPlayer owner, Vec3 at, String name, float volume, float pitch) {
        var event = event(name);
        double range = event.getRange(volume);
        var packet = new ClientboundSoundPacket(Holder.direct(event), SoundSource.HOSTILE,
                at.x, at.y, at.z, volume, pitch, level.random.nextLong());
        for (var listener : level.players()) {
            if ((listener != owner || name.equals("helicopter_fire")) && listener.distanceToSqr(at) <= range * range) {
                listener.connection.send(packet);
            }
        }
    }

    static void impact(ServerLevel level, Vec3 at, int weapon) {
        world(level, at, weapon == 2 ? "impact_heavy" : "impact_medium", 1.15f, 1.0f);
    }

    static void missile(ServerPlayer pilot, Vec3 at, boolean boosted) {
        String key = boosted ? "missile_boost" : "missile_launch";
        var event = event(key);
        pilot.serverLevel().playSound(pilot, at.x, at.y, at.z, event, SoundSource.PLAYERS, 1.3f, 1f);
        pilot.playNotifySound(event, SoundSource.PLAYERS, .92f, 1f);
    }
}
