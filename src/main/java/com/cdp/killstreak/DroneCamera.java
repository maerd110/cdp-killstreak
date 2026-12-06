package com.cdp.killstreak;

import com.mojang.blaze3d.shaders.FogShape;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayDeque;
import java.util.Deque;

@Mod.EventBusSubscriber(modid = KillstreakMod.ID, value = Dist.CLIENT)
public final class DroneCamera {
    private static final int INPUT_HISTORY = 24;
    private static final Deque<StreakNetwork.PilotInput> INPUTS = new ArrayDeque<>();
    private static StreakNetwork.FlightFrame frame;
    private static AABB limits;
    private static int range;
    private static Marker anchor;
    private static CameraType previousCameraType;
    private static Vec3 predicted = Vec3.ZERO;
    private static Vec3 velocity = Vec3.ZERO;
    private static Vec3 displayCorrection = Vec3.ZERO;
    private static int sequence;
    private static float speed;
    private static RemotePhase phase = RemotePhase.NONE;
    private static float viewYaw, viewPitch;
    private static int gunshipAge;
    static final float GUNSHIP_EXTERIOR_END = StreakService.GUNSHIP_FLYBY_TICKS / (float) StreakService.GUNSHIP_INTRO_TICKS;
    static final float GUNSHIP_CONSOLE_END = (StreakService.GUNSHIP_FLYBY_TICKS + StreakService.GUNSHIP_CONSOLE_TICKS)
            / (float) StreakService.GUNSHIP_INTRO_TICKS;
    private static Vec3 lastRoverBase = Vec3.ZERO, roverBase = Vec3.ZERO, renderedRoverBase = Vec3.ZERO;
    private static float lastRoverTilt, roverTilt;
    private static float hullYaw, lastHullYaw, currentHullYaw, renderedHullYaw;
    private static final RoverMotion.Wheels roverWheels = new RoverMotion.Wheels();
    private static Vec3 lastGunshipSensor = Vec3.ZERO, gunshipSensor = Vec3.ZERO;
    private static Vec3 renderedGunshipSensor = Vec3.ZERO;
    private static long lastGunshipFrame;
    private static float flybyProgress, flybyYaw;
    private static float flybyHeading;
    private static boolean flybyHeadingReady;

    private static Vec3 controlOrigin = Vec3.ZERO;

    private DroneCamera() {}

    static boolean active() { return anchor != null; }
    static float viewYaw() { return viewYaw; }
    static float viewPitch() { return viewPitch; }
    static Vec3 position(float partialTick) { return anchor == null ? Vec3.ZERO : anchor.getPosition(partialTick); }
    static float speed() { return speed; }
    static Vec3 roverRenderBase() { return renderedRoverBase; }
    static float roverHullYaw() { return renderedHullYaw; }
    static RoverMotion.Wheels roverWheels() { return roverWheels; }
    static float gunshipIntro() { return phase == RemotePhase.GUNSHIP ? flybyProgress : 1; }

    public static boolean remoteLook(Entity entity, double yaw, double pitch) {
        if (!ownsView() || entity != Minecraft.getInstance().player) return false;
        viewYaw = Mth.wrapDegrees(viewYaw + (float) yaw * .15f);
        viewPitch = Mth.clamp(viewPitch + (float) pitch * .15f, -90, 90);
        return true;
    }

    public static boolean ownsView() { return active() && StreakClient.hasRemoteView(); }

    static void receive(StreakNetwork.FlightFrame update) {
        if (StreakClient.remoteEntityId() != update.entityId()) return;
        if (update.limits() != null) {
            limits = update.limits();
            range = update.range();
        }
        controlOrigin = update.origin();
        sequence = Math.max(sequence, update.sequence());
        frame = update;
    }

    static void tick(Minecraft client, int droneId) {
        if (client.player == null || client.level == null || droneId < 0) {
            close(client);
            return;
        }
        var nextPhase = StreakClient.remotePhase();
        Entity aircraft = client.level.getEntity(droneId);
        if (aircraft != null && (!aircraft.isAlive()
                || !(aircraft instanceof BombDrone || aircraft instanceof AirToGroundMissile || aircraft instanceof SupportAircraft))) return;
        if (anchor == null) {
            if (limits == null || frame == null || frame.entityId() != droneId) return;
            attach(client, frame.position(), nextPhase);
        }
        if (client.getCameraEntity() != anchor) client.setCameraEntity(anchor);
        client.gameRenderer.setRenderHand(false);
        if (phase != nextPhase) {
            phase = nextPhase;
            INPUTS.clear();
        }
        if (client.options.getCameraType() != CameraType.FIRST_PERSON) client.options.setCameraType(CameraType.FIRST_PERSON);
        reconcile(aircraft, controlOrigin);

        var keys = client.options;
        int buttons = (phase.drone() || phase.groundControl() && StreakClient.remoteWeapon() == 0) && client.screen == null ? pressed(keys.keyUp, 0) | pressed(keys.keyDown, 1) | pressed(keys.keyLeft, 2)
                | pressed(keys.keyRight, 3) | pressed(keys.keyJump, 4) | pressed(keys.keyShift, 5) : 0;
        if (phase.groundControl() && client.screen == null && client.isWindowActive()) {
            long window = client.getWindow().getWindow();
            buttons |= arrow(window, org.lwjgl.glfw.GLFW.GLFW_KEY_UP, 0) | arrow(window, org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN, 1)
                    | arrow(window, org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT, 2) | arrow(window, org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT, 3);
        }
        if ((phase.burstWeapon() && StreakClient.remoteWeapon() == 0 || phase == RemotePhase.GUNSHIP && gunshipAge > StreakService.GUNSHIP_INTRO_TICKS)
                && ClientRewardInput.primaryHeld()) buttons |= 64;
        limitViewPitch();
        var input = new StreakNetwork.PilotInput(++sequence, buttons, viewYaw, viewPitch);
        if (INPUTS.size() == INPUT_HISTORY) INPUTS.removeFirst();
        INPUTS.addLast(input);
        StreakNetwork.pilot(input);
        predicted = advance(aircraft, predicted, input, controlOrigin);
        displayCorrection = displayCorrection.scale(0.64);
        Vec3 display = predicted.add(displayCorrection);
        if (phase == RemotePhase.GUNSHIP) {
            gunshipAge++;
            lastGunshipSensor = gunshipSensor;
            gunshipSensor = display.add(0, -.85, 0);
            return;
        }
        if (phase == RemotePhase.ATTACK_DRONE && aircraft != null) display = display.add(0, aircraft.getBbHeight() / 2, 0);
        if (phase.groundControl() && aircraft != null) {
            Vec3 forward = Vec3.directionFromRotation(0, hullYaw);
            double acceleration = display.subtract(roverBase).subtract(roverBase.subtract(lastRoverBase)).dot(forward);
            lastRoverTilt = roverTilt;
            roverTilt = Mth.lerp(.32f, roverTilt, (float) Mth.clamp(acceleration * -12, -.65, .65));
            lastRoverBase = roverBase;
            roverBase = display;
            lastHullYaw = currentHullYaw;
            currentHullYaw = hullYaw;
            roverWheels.move(predicted, hullYaw);
            speed = (float) velocity.horizontalDistance();
            return;
        }
        anchor.setOldPosAndRot();
        anchor.setPos(display.x, display.y, display.z);
    }

    private static void reconcile(Entity aircraft, Vec3 body) {
        if (frame == null) return;
        while (!INPUTS.isEmpty() && INPUTS.peekFirst().sequence() <= frame.sequence()) INPUTS.removeFirst();
        Vec3 confirmed = frame.position();
        speed = frame.speed();
        velocity = frame.velocity();
        if (phase.groundControl()) hullYaw = frame.hullYaw();
        for (var input : INPUTS) confirmed = advance(aircraft, confirmed, input, body);
        Vec3 previousDisplay = predicted.add(displayCorrection);
        displayCorrection = previousDisplay.distanceToSqr(confirmed) < 2.25 ? previousDisplay.subtract(confirmed) : Vec3.ZERO;
        predicted = confirmed;
        frame = null;
    }

    private static Vec3 advance(Entity aircraft, Vec3 from, StreakNetwork.PilotInput input, Vec3 body) {
        if (aircraft instanceof BombDrone drone) {
            if (drone.rover()) hullYaw = RoverMotion.steer(hullYaw, input);
            var step = drone.motion(from, velocity, hullYaw, input, limits, body, range);
            velocity = step.velocity();
            speed = (float) velocity.length();
            return step.position();
        }
        if (phase == RemotePhase.GUNSHIP) return from.add(velocity);
        if (!(aircraft instanceof AirToGroundMissile missile)) return from;
        if (phase == RemotePhase.ARMED) return MissileMotion.cruise(missile, from, velocity, limits);
        if (!phase.movingMissile()) return from;
        speed = MissileMotion.speed(speed, phase);
        Vec3 to = MissileMotion.destination(from, input, speed);
        if (!aircraft.level().hasChunkAt(BlockPos.containing(to)) || to.x < limits.minX || to.x >= limits.maxX
                || to.z < limits.minZ || to.z >= limits.maxZ) return from;
        var hit = MissileMotion.blockHit(missile, from, to);
        return hit.getType() == HitResult.Type.MISS ? to : hit.getLocation().add(Vec3.atLowerCornerOf(hit.getDirection().getNormal()).scale(0.04));
    }

    private static int pressed(KeyMapping mapping, int bit) { return mapping.isDown() ? 1 << bit : 0; }

    private static int arrow(long window, int key, int bit) {
        return org.lwjgl.glfw.GLFW.glfwGetKey(window, key) == org.lwjgl.glfw.GLFW.GLFW_PRESS ? 1 << bit : 0;
    }

    private static void attach(Minecraft client, Vec3 position, RemotePhase nextPhase) {
        predicted = position;
        previousCameraType = client.options.getCameraType();
        anchor = new Marker(EntityType.MARKER, client.level);
        anchor.setPos(position.x, position.y, position.z);
        anchor.setOldPosAndRot();
        if (nextPhase == RemotePhase.GUNSHIP) {
            lastGunshipSensor = gunshipSensor = renderedGunshipSensor = position.add(0, -.85, 0);
            lastGunshipFrame = System.nanoTime();
        } else if (nextPhase.groundControl()) {
            lastRoverBase = roverBase = renderedRoverBase = position;
        }
        client.setCameraEntity(anchor);
        client.gameRenderer.setRenderHand(false);
        viewYaw = client.player.getYRot();
        viewPitch = client.player.getXRot();
        if (nextPhase.missile()) {
            viewPitch = MissileMotion.START_PITCH;
        } else if (nextPhase == RemotePhase.GUNSHIP) {
            Vec3 delta = new Vec3(limits.getCenter().x, limits.minY + 1.4, limits.getCenter().z).subtract(position);
            viewYaw = yaw(delta);
            viewPitch = pitch(delta);
        } else if (nextPhase.groundControl() && client.level.getEntity(StreakClient.remoteEntityId()) instanceof BombDrone rover) {
            hullYaw = lastHullYaw = currentHullYaw = renderedHullYaw = frame.hullYaw();
            roverWheels.reset(position, hullYaw, rover.wheels());
            viewYaw = rover.turretYaw();
            viewPitch = rover.turretPitch();
        }
        KeyMapping.setAll();
    }

    static void close(Minecraft client) {
        if (anchor != null) {
            if (client.getCameraEntity() == anchor) client.setCameraEntity(client.player);
            client.options.setCameraType(previousCameraType);
            client.gameRenderer.setRenderHand(true);
            anchor = null;
        }
        frame = null;
        limits = null;
        controlOrigin = Vec3.ZERO;
        sequence = 0;
        speed = 0;
        velocity = Vec3.ZERO;
        phase = RemotePhase.NONE;
        gunshipAge = 0;
        flybyProgress = 0;
        lastRoverTilt = roverTilt = 0;
        flybyHeadingReady = false;
        INPUTS.clear();
        displayCorrection = Vec3.ZERO;
    }

    @SubscribeEvent
    public static void prepareRemoteFrame(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START || anchor == null) return;
        var client = Minecraft.getInstance();
        if (client.level == null || client.player == null) return;
        float partial = event.renderTickTime;
        if (phase.groundControl() && client.level.getEntity(StreakClient.remoteEntityId()) instanceof BombDrone rover) {
            renderedRoverBase = lastRoverBase.lerp(roverBase, partial);
            renderedHullYaw = Mth.rotLerp(partial, lastHullYaw, currentHullYaw);
            Vec3 optic = RoverMotion.opticPosition(rover, renderedRoverBase, viewYaw);
            anchor.setPos(optic.x, optic.y, optic.z);
            anchor.setOldPosAndRot();
            return;
        }
        if (phase != RemotePhase.GUNSHIP) return;
        flybyProgress = Mth.clamp((gunshipAge - 1 + partial) / StreakService.GUNSHIP_INTRO_TICKS, 0, 1);
        var sample = lastGunshipSensor.lerp(gunshipSensor, partial);
        long now = System.nanoTime();
        double elapsed = Mth.clamp((now - lastGunshipFrame) * 1e-9, 0, .1);
        lastGunshipFrame = now;
        // Limit catch-up following a delayed server position update to keep the camera path continuous.
        var correction = sample.subtract(renderedGunshipSensor);
        double maxStep = Math.max(elapsed, 1d / 240) * 17;
        if (correction.lengthSqr() > maxStep * maxStep) correction = correction.normalize().scale(maxStep);
        renderedGunshipSensor = renderedGunshipSensor.add(correction);
        Vec3 sensor = renderedGunshipSensor;
        Vec3 view = sensor;
        if (flybyProgress < GUNSHIP_EXTERIOR_END && client.level.getEntity(StreakClient.remoteEntityId()) instanceof SupportAircraft hull) {
            // Use the same pose the renderer uses so the close pass stays locked to the hull.
            float hullHeading = Mth.rotLerp(partial, hull.yRotO, hull.getYRot());
            float rotation = (180 - hullHeading) * Mth.DEG_TO_RAD;
            float t = flybyProgress / GUNSHIP_EXTERIOR_END;
            float age = hull.tickCount + partial;
            Vec3 mount = GunshipFlyby.cameraPosition(t)
                    .xRot(-GunshipFlyby.aircraftPitch(age) * Mth.DEG_TO_RAD)
                    .zRot(-GunshipFlyby.aircraftRoll(age) * Mth.DEG_TO_RAD);
            view = hull.getPosition(partial).add(0, .42 + GunshipFlyby.aircraftLift(age), 0).add(mount.yRot(rotation));
            // Pan only with the aircraft's heading. The move to port comes entirely from the track.
            if (!flybyHeadingReady) {
                flybyYaw = flybyHeading = hullHeading;
                flybyHeadingReady = true;
            } else {
                float blend = (float) -Math.expm1(-elapsed / .115);
                flybyHeading = Mth.rotLerp(blend, flybyHeading, hullHeading);
                flybyYaw = Mth.rotLerp(blend, flybyYaw, flybyHeading);
            }
        }
        anchor.setPos(view.x, view.y, view.z);
        anchor.setOldPosAndRot();
    }

    @SubscribeEvent
    public static void setAerialFog(ViewportEvent.RenderFog event) {
        var level = Minecraft.getInstance().level;
        if (anchor == null || level == null || event.getCamera().getEntity() != anchor || !phase.trackingTargets()
                || gunshipIntro() < 1 || event.getMode() != FogRenderer.FogMode.FOG_TERRAIN || event.getType() != FogType.NONE) return;
        float far = Math.max(event.getFarPlaneDistance(),
                (float) (event.getCamera().getPosition().y - level.getMinBuildHeight() + 48));
        event.setNearPlaneDistance(Math.max(event.getNearPlaneDistance(), far - 55));
        event.setFarPlaneDistance(far);
        event.setFogShape(FogShape.CYLINDER);
        event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void pointCamera(ViewportEvent.ComputeCameraAngles event) {
        applyRemoteAngles(event);
        MortarCameraShake.apply(event);
    }

    private static void applyRemoteAngles(ViewportEvent.ComputeCameraAngles event) {
        var client = Minecraft.getInstance();
        if (anchor == null || event.getCamera().getEntity() != anchor || client.player == null) return;
        limitViewPitch();
        event.setYaw(viewYaw);
        event.setRoll(0);
        if (phase == RemotePhase.GUNSHIP) {
            if (gunshipIntro() < GUNSHIP_EXTERIOR_END) {
                float t = gunshipIntro() / GUNSHIP_EXTERIOR_END;
                float elapsed = t * StreakService.GUNSHIP_FLYBY_TICKS;
                float tail = GunshipFlyby.tailSway(elapsed);
                event.setYaw(flybyYaw + tail * .19f * Mth.sin(elapsed * .093f));
                event.setPitch(tail * .15f * Mth.sin(elapsed * .091f));
                event.setRoll(tail * .53f * Mth.sin(elapsed * .117f) + GunshipFlyby.wingRoll(GunshipFlyby.railProgress(t)));
                return;
            }
            Vec3 shake = gunshipIntro() >= 1 ? FlightEffects.gunshipShake() : Vec3.ZERO;
            event.setPitch(viewPitch + (float) shake.x);
            event.setYaw(viewYaw + (float) shake.y);
            event.setRoll((float) shake.z);
            return;
        }
        float tilt = phase.groundControl() ? Mth.lerp((float) event.getPartialTick(), lastRoverTilt, roverTilt) : 0;
        event.setPitch(viewPitch + tilt - FlightEffects.recoil());
    }

    private static void limitViewPitch() {
        if (phase.missile()) viewPitch = MissileMotion.cameraPitch(viewPitch, phase);
        else if (phase == RemotePhase.GUNSHIP) viewPitch = SupportService.gunshipPitch(viewPitch);
    }

    static float ease(float amount) {
        float t = Mth.clamp(amount, 0, 1);
        return t * t * t * (t * (6 * t - 15) + 10);
    }

    private static float yaw(Vec3 delta) { return (float) Math.toDegrees(Math.atan2(-delta.x, delta.z)); }
    private static float pitch(Vec3 delta) { return (float) Math.toDegrees(Math.atan2(-delta.y, delta.horizontalDistance())); }
}
