package com.cdp.killstreak;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.util.Mth;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class FlightAudio {
    private static final Map<Integer, Loop> LOOPS = new HashMap<>();
    private static final Map<Integer, VehicleSound> ROTORS = new HashMap<>();
    private static ClientLevel currentLevel;
    private static int clientTicks;
    private static List<IntroLoop> intro = List.of();
    private static int consoleCues;
    private static final int[] lastRounds = new int[3];
    private static int controlledGunship = -1;
    private static int activeCannon, nextMountSound, nextIdleSound, reloadAt, reloadingCannon = -1;
    private static float mountYaw, mountPitch;

    private FlightAudio() {}

    static void tick(Minecraft client) {
        switchLevel(client);
        if (client.level == null || client.player == null) return;
        clientTicks++;
        tickIntro(client);
        tickGunshipMechanics(client);
        ROTORS.values().removeIf(sound -> !sound.update(client));
        int observer = DroneCamera.active() ? StreakClient.remoteEntityId() : -1;
        LOOPS.entrySet().removeIf(entry -> {
            var loop = entry.getValue();
            if (!loop.isStopped() && loop.own == (entry.getKey() == observer)) return false;
            client.getSoundManager().stop(loop);
            return true;
        });
        if (clientTicks % 4 != 0) return;
        for (var entity : client.level.entitiesForRendering()) {
            if (!entity.isAlive()) continue;
            var kind = StreakNetwork.VehicleSoundKind.of(entity);
            if (kind != null) {
                var rotor = ROTORS.get(entity.getId());
                float activity = (float) entity.position().distanceTo(new Vec3(entity.xOld, entity.yOld, entity.zOld));
                if (rotor == null) updateRotor(client, new StreakNetwork.RotorFeed(entity.getId(), entity.position(), true, kind, activity));
                else if (clientTicks - rotor.heardAt >= 5) rotor.follow(entity.position(), activity);
                continue;
            }
            if (LOOPS.containsKey(entity.getId())) continue;
            String key = loopFor(entity);
            if (key == null) continue;
            var sound = new Loop(entity, key, entity.getId() == observer);
            LOOPS.put(entity.getId(), sound);
            client.getSoundManager().play(sound);
        }
    }

    static void close(Minecraft client) {
        LOOPS.values().forEach(client.getSoundManager()::stop);
        LOOPS.clear();
        ROTORS.values().forEach(sound -> sound.stop(client));
        ROTORS.clear();
        stopIntro(client);
        controlledGunship = reloadingCannon = -1;
        clientTicks = 0;
        currentLevel = null;
    }

    private static void switchLevel(Minecraft client) {
        if (client.level == currentLevel) return;
        close(client);
        currentLevel = client.level;
    }

    static void receiveRotor(StreakNetwork.RotorFeed feed) {
        var client = Minecraft.getInstance();
        if (client.level == null || client.player == null) return;
        switchLevel(client);
        updateRotor(client, feed);
    }

    private static void updateRotor(Minecraft client, StreakNetwork.RotorFeed feed) {
        var rotor = ROTORS.get(feed.entity());
        if (rotor == null || rotor.hostile != feed.hostile() || rotor.kind != feed.kind()) {
            if (rotor != null) rotor.stop(client);
            ROTORS.put(feed.entity(), new VehicleSound(client, feed));
        } else {
            rotor.follow(feed.position(), feed.activity());
        }
    }

    private static void tickGunshipMechanics(Minecraft client) {
        if (!DroneCamera.active() || StreakClient.remotePhase() != RemotePhase.GUNSHIP || DroneCamera.gunshipIntro() < 1) {
            controlledGunship = reloadingCannon = -1;
            return;
        }
        int gunship = StreakClient.remoteEntityId();
        int selected = StreakClient.remoteWeapon();
        float yaw = DroneCamera.viewYaw(), pitch = DroneCamera.viewPitch();
        if (controlledGunship != gunship) {
            controlledGunship = gunship;
            activeCannon = selected;
            nextMountSound = clientTicks + 18;
            nextIdleSound = clientTicks + 55;
            mountYaw = yaw;
            mountPitch = pitch;
            for (int cannon = 0; cannon < lastRounds.length; cannon++) lastRounds[cannon] = StreakClient.cannonAmmo(cannon);
            return;
        }
        boolean switched = selected != activeCannon;
        boolean slewing = Math.abs(Mth.wrapDegrees(yaw - mountYaw)) + Math.abs(pitch - mountPitch) > 4;
        if (switched || slewing && clientTicks >= nextMountSound) {
            playMechanism(client, "gunship_mount", switched ? .36f : .25f, switched ? .91f : 1f);
            nextMountSound = clientTicks + 25;
            nextIdleSound = Math.max(nextIdleSound, clientTicks + 35);
            mountYaw = yaw;
            mountPitch = pitch;
            activeCannon = selected;
        } else if (clientTicks >= nextIdleSound) {
            playMechanism(client, "gunship_feed", .15f, 1f);
            nextIdleSound = clientTicks + 100 + client.level.random.nextInt(62);
        }
        for (int cannon = 0; cannon < lastRounds.length; cannon++) {
            int remaining = StreakClient.cannonAmmo(cannon);
            int magazine = switch (cannon) { case 0 -> 30; case 1 -> 6; default -> 1; };
            if (remaining > 0 && (remaining - 1) / magazine < (lastRounds[cannon] - 1) / magazine) {
                reloadingCannon = cannon;
                reloadAt = clientTicks + (cannon == 2 ? 9 : 5);
            }
            lastRounds[cannon] = remaining;
        }
        if (reloadingCannon >= 0 && clientTicks >= reloadAt) {
            boolean heavy = reloadingCannon == 2;
            playMechanism(client, heavy ? "gunship_breech" : "gunship_feed", heavy ? .54f : .40f, heavy ? .94f : 1.05f);
            reloadingCannon = -1;
        }
    }

    private static void playMechanism(Minecraft client, String sound, float volume, float pitch) {
        client.getSoundManager().play(SimpleSoundInstance.forUI(RewardSounds.event(sound), pitch, volume));
    }

    private static void tickIntro(Minecraft client) {
        float progress = DroneCamera.gunshipIntro();
        if (!DroneCamera.active() || StreakClient.remotePhase() != RemotePhase.GUNSHIP || progress >= 1) {
            stopIntro(client);
            return;
        }
        if (intro.isEmpty()) {
            intro = java.util.Arrays.stream(IntroLayer.values()).map(IntroLoop::new).toList();
            intro.forEach(client.getSoundManager()::play);
        }
        float console = (progress - DroneCamera.GUNSHIP_EXTERIOR_END)
                / (DroneCamera.GUNSHIP_CONSOLE_END - DroneCamera.GUNSHIP_EXTERIOR_END);
        if ((consoleCues == 0 && console >= .21f) || (consoleCues == 1 && console >= .73f)) {
            consoleCues++;
            client.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.LEVER_CLICK,
                    consoleCues == 1 ? .63f : .73f, .55f));
        }
    }

    private static void stopIntro(Minecraft client) {
        if (intro.isEmpty()) return;
        intro.forEach(client.getSoundManager()::stop);
        intro = List.of();
        consoleCues = 0;
    }

    private static String loopFor(Entity e) {
        if (e instanceof SupportAircraft craft) {
            if (craft.strikeBomb()) return null;
            return craft.gunship() || craft.strikeJet() ? "engine_plane" : null;
        }
        if (e instanceof UavAircraft) return "engine_plane";
        if (e instanceof AirToGroundMissile missile && missile.engineStage() > 0) return "missile_wind";
        return null;
    }

    private static final class VehicleSound {
        final int entity;
        final boolean hostile;
        final StreakNetwork.VehicleSoundKind kind;
        Vec3 position, target;
        int heardAt, nextPlaybackCheck;
        float gain, pan, activity, moving;
        final List<RotorLoop> layers;

        VehicleSound(Minecraft client, StreakNetwork.RotorFeed feed) {
            entity = feed.entity();
            hostile = feed.hostile();
            kind = feed.kind();
            position = target = feed.position();
            activity = feed.activity();
            heardAt = clientTicks;
            layers = switch (kind) {
                case HELICOPTER -> List.of(new RotorLoop(this, "rotor_helo", .75f, .91f), new RotorLoop(this, "engine_helo", .54f, 1f));
                case CARGO -> List.of(new RotorLoop(this, "rotor_helo", .47f, .83f), new RotorLoop(this, "engine_helo", .26f, .91f));
                case DRONE -> List.of(new RotorLoop(this, "rotor_drone", .44f, 1.16f));
                case ATTACK_DRONE -> List.of(new RotorLoop(this, "rotor_drone", .54f, .95f));
                case ROVER -> List.of(new RotorLoop(this, "rover_engine", .78f, .82f), new RotorLoop(this, "rover_wheels", .62f, .85f));
            };
            update(client);
        }

        void follow(Vec3 position, float activity) {
            target = position;
            this.activity = activity;
            heardAt = clientTicks;
        }

        boolean update(Minecraft client) {
            int age = clientTicks - heardAt;
            if (age >= 18) {
                stop(client);
                return false;
            }
            position = position.lerp(target, .33);
            boolean controlled = DroneCamera.active() && StreakClient.remoteEntityId() == entity;
            Vec3 delta = controlled ? Vec3.ZERO : position.subtract(client.player.position());
            double range = kind.range;
            double distance = (delta.horizontalDistanceSqr() + delta.y * delta.y * .085) / (range * range);
            gain = (float) (1 / (1 + 1.45 * distance)) * (1 - DroneCamera.ease((float) ((distance - .65) / .65)))
                    * (1 - DroneCamera.ease((age - 10) / 8f));
            Vec3 right = Vec3.directionFromRotation(0, client.player.getYRot() + 90);
            double bearing = delta.dot(right) / Math.max(12, delta.horizontalDistance());
            pan = Mth.lerp(.38f, pan, (float) bearing * .52f);
            moving = Mth.lerp(.29f, moving, Mth.clamp(activity * (kind == StreakNetwork.VehicleSoundKind.ROVER ? 3.2f : 1.4f), 0, 1));
            layers.forEach(RotorLoop::tick);
            if (clientTicks >= nextPlaybackCheck && gain > .015f) {
                nextPlaybackCheck = clientTicks + 12;
                for (var layer : layers) {
                    if (!client.getSoundManager().isActive(layer)) client.getSoundManager().play(layer);
                }
            }
            return true;
        }

        void stop(Minecraft client) {
            layers.forEach(client.getSoundManager()::stop);
        }
    }

    private static final class RotorLoop extends AbstractTickableSoundInstance {
        final VehicleSound aircraft;
        final float mix, basePitch;
        final String sound;

        RotorLoop(VehicleSound aircraft, String sound, float mix, float pitch) {
            super(RewardSounds.event(sound), aircraft.hostile ? SoundSource.HOSTILE : SoundSource.NEUTRAL, RandomSource.create());
            this.aircraft = aircraft;
            this.sound = sound;
            this.mix = mix;
            this.basePitch = pitch;
            looping = true;
            // Mix distance and bearing relative to the listener once, independent of world height.
            relative = true;
            attenuation = Attenuation.NONE;
        }

        @Override public boolean canStartSilent() { return sound.equals("rover_wheels"); }

        @Override public void tick() {
            x = aircraft.pan;
            y = 0;
            z = -.85;
            volume = mix * aircraft.gain;
            pitch = basePitch + aircraft.moving * .21f;
            if (sound.equals("rover_wheels")) volume *= aircraft.moving;
            else if (sound.equals("rover_engine")) volume *= .48f + aircraft.moving * .52f;
        }
    }

    private enum IntroLayer {
        ENGINE("engine_plane"), WIND("gunship_wind"), CABIN("gunship_cabin"),
        PROPELLER("gunship_propeller"), MOISTURE("gunship_moisture"), RATTLE("gunship_cabin_rattle");

        final String sound;

        IntroLayer(String sound) { this.sound = sound; }
    }

    private static final class IntroLoop extends AbstractTickableSoundInstance {
        final IntroLayer layer;

        IntroLoop(IntroLayer layer) {
            super(RewardSounds.event(layer.sound), SoundSource.AMBIENT, RandomSource.create());
            this.layer = layer;
            relative = true;
            attenuation = Attenuation.NONE;
            looping = true;
            tick();
        }

        @Override public boolean canStartSilent() { return true; }

        @Override public void tick() {
            float outside = DroneCamera.GUNSHIP_EXTERIOR_END;
            float console = DroneCamera.GUNSHIP_CONSOLE_END;
            float progress = DroneCamera.gunshipIntro();
            float t = GunshipFlyby.railProgress(Math.min(1f, progress / outside));
            float wing = GunshipFlyby.wingPass(t);
            float approach = DroneCamera.ease(t / .62f);
            float flyby = DroneCamera.ease(progress / .06f) * (1 - DroneCamera.ease((progress - outside + .072f) / .094f));
            float cabin = DroneCamera.ease((progress - outside + .025f) / .081f)
                    * (1 - DroneCamera.ease((progress - console) / (1 - console)));
            volume = switch (layer) {
                case ENGINE -> flyby * (.68f + .41f * approach);
                case WIND -> flyby * (.66f + .24f * wing + .17f * Mth.sin(t * 14f));
                case PROPELLER -> flyby * (.20f * approach + .97f * wing);
                case MOISTURE -> flyby * (.56f * (1 - DroneCamera.ease(t / .53f)) + .43f * wing);
                case CABIN -> .82f * cabin;
                case RATTLE -> cabin * (.34f + .12f * Mth.sin(progress * 29f));
            };
            pitch = switch (layer) {
                case ENGINE -> .76f + .16f * approach - .14f * DroneCamera.ease((t - .79f) / .21f);
                case WIND, MOISTURE -> .92f + .15f * wing;
                case PROPELLER -> 1.02f - .23f * DroneCamera.ease((t - .75f) / .21f);
                case CABIN, RATTLE -> 1f;
            };
            if (layer == IntroLayer.PROPELLER) {
                x = -.55 + .83 * DroneCamera.ease((t - .64f) / .22f);
                z = -.85;
            }
        }
    }

    private static final class Loop extends AbstractTickableSoundInstance {
        final Entity aircraft;
        final boolean own;

        Loop(Entity aircraft, String key, boolean own) {
            super(RewardSounds.event(key), SoundSource.PLAYERS, RandomSource.create());
            this.aircraft = aircraft;
            this.own = own;
            looping = true;
            delay = 0;
            relative = own;
            attenuation = own ? Attenuation.NONE : Attenuation.LINEAR;
            update();
        }

        @Override public void tick() {
            if (!aircraft.isAlive() || aircraft.level() != Minecraft.getInstance().level) {
                stop();
                return;
            }
            update();
        }

        private void update() {
            if (!own) {
                x = aircraft.getX();
                y = aircraft.getY();
                z = aircraft.getZ();
            }
            if (aircraft instanceof SupportAircraft craft) {
                volume = craft.strikeJet() ? 1.2f : own ? .51f * DroneCamera.ease((DroneCamera.gunshipIntro() - .95f) / .05f) : .91f;
                pitch = craft.strikeJet() ? 1.22f : craft.gunship() ? .79f : .92f;
            } else if (aircraft instanceof AirToGroundMissile missile) {
                volume = missile.engineStage() == 2 ? .88f : .62f;
                pitch = missile.engineStage() == 2 ? 1.35f : .97f;
            } else {
                volume = .38f;
                pitch = 1.24f;
            }
        }

        @Override public boolean canStartSilent() { return own; }
    }
}
