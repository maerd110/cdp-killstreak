package com.cdp.killstreak;

import net.minecraft.Util;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayDeque;

@Mod.EventBusSubscriber(modid = KillstreakMod.ID, value = Dist.CLIENT)
public final class MortarCameraShake {
    private static final double SHAKE_RANGE = 64, REFERENCE_DISTANCE = 20;
    private record Impact(Vec3 center, float strength, long started, MortarShakeWave wave) {}
    private static final ArrayDeque<Impact> impacts = new ArrayDeque<>();

    private MortarCameraShake() {}

    static double shakeStrength(double distance, boolean damaged, double lethalRadius) {
        double falloff = Math.max(0, 1 - Math.max(distance, REFERENCE_DISTANCE) / SHAKE_RANGE);
        if (distance >= REFERENCE_DISTANCE) return falloff * falloff;
        double peakDistance = damaged ? 0 : lethalRadius;
        double peak = damaged ? 16 : 3;
        double proximity = distance <= peakDistance ? 1 : (REFERENCE_DISTANCE - distance) / (REFERENCE_DISTANCE - peakDistance);
        return falloff * falloff * (1 + (peak - 1) * proximity);
    }

    static void start(StreakNetwork.MortarImpact hit) {
        if (hit.distanceSquared() >= SHAKE_RANGE * SHAKE_RANGE) return;
        float strength = (float) shakeStrength(Math.sqrt(hit.distanceSquared()), hit.damaged(), hit.lethalRadius());
        if (impacts.size() >= 16) impacts.removeFirst();
        impacts.addLast(new Impact(hit.center(), strength, Util.getMillis(), MortarShakeWave.pick()));
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ClientLevel) impacts.clear();
    }

    static void apply(ViewportEvent.ComputeCameraAngles event) {
        long now = Util.getMillis();
        if (impacts.isEmpty()) return;
        impacts.removeIf(impact -> now - impact.started() >= impact.wave().durationMs);
        if (impacts.isEmpty()) return;

        Vec3 camera = event.getCamera().getPosition();
        float yaw = event.getYaw(), pitch = event.getPitch();
        Vec3 forward = Vec3.directionFromRotation(pitch, yaw);
        Vec3 right = Vec3.directionFromRotation(0, yaw + 90);
        Vec3 up = right.cross(forward);
        double pitchKick = 0, yawKick = 0, rollKick = 0;
        for (Impact impact : impacts) {
            Vec3 toBlast = impact.center().subtract(camera);
            double distance = toBlast.length();
            Vec3 direction = distance < .001 ? forward : toBlast.scale(1 / distance);
            double side = direction.dot(right), front = direction.dot(forward), above = direction.dot(up);
            int age = (int) (now - impact.started());
            var wave = impact.wave();
            double kick = impact.strength() * wave.kick[age];
            pitchKick += (6.8 * above - 6 * front) * kick + impact.strength() * wave.pitch[age];
            yawKick += -6.4 * side * kick + impact.strength() * wave.yaw[age];
            rollKick += -4.8 * side * kick + impact.strength() * wave.roll[age];
        }
        // These limits allow one full-strength impact and bound simultaneous impacts.
        event.setPitch(pitch + (float) Mth.clamp(pitchKick, -58, 58));
        event.setYaw(yaw + (float) Mth.clamp(yawKick, -42, 42));
        event.setRoll(event.getRoll() + (float) Mth.clamp(rollKick, -32, 32));
    }
}
