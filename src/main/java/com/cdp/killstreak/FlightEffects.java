package com.cdp.killstreak;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.ArrayDeque;
import java.util.Deque;

@Mod.EventBusSubscriber(modid = KillstreakMod.ID, value = Dist.CLIENT)
public final class FlightEffects {
    // Attack and settle times in milliseconds, with angular amplitudes in degrees.
    private record Shake(float attack, float settle, float pitch, float yaw, float roll, float cycles) {}
    private record GunshipShot(long time, Shake shake, int side) {}
    private static final Shake[] GUNSHIP_SHAKE = {
            new Shake(18, 160, .32f, .12f, .19f, 1.4f),
            new Shake(24, 240, .72f, .24f, .38f, 1.6f),
            new Shake(32, 420, 1.22f, .43f, .66f, 1.8f)
    };
    private static final Deque<GunshipShot> gunshipShots = new ArrayDeque<>();
    private static int nextKickSide = 1;
    private static long fired, hit;
    private static int weapon;
    private static boolean contact;
    private static Vec3 lastImpact;
    private static float screenX, screenY;
    private static boolean impactVisible;

    private FlightEffects() {}

    static void receive(StreakNetwork.ShotFx effect) {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        if (effect.weapon() == AircraftWeapons.HELICOPTER) {
            if (level.getEntity(effect.entity()) instanceof SupportAircraft helicopter && !helicopter.gunship()) {
                helicopter.showMuzzleFlash(effect.aim().subtract(effect.origin()).normalize());
            }
            return;
        }
        var pos = effect.origin();
        if (effect.impact() && effect.weapon() >= 0) GunshipBlast.add(level, pos, effect.weapon(), effect.explosive());
        if (effect.entity() != StreakClient.remoteEntityId()) return;
        if (effect.impact()) {
            hit = Util.getMillis();
            contact = effect.hit();
            lastImpact = pos;
            if (effect.explosive()) {
                boolean heavy = effect.weapon() == 2;
                var sound = RewardSounds.event(heavy ? "impact_heavy" : "impact_medium");
                Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, 1f, heavy ? .42f : .28f));
            } else if (effect.weapon() < 0) {
                for (int i = 0; i < 9; i++) {
                    var random = level.random;
                    level.addAlwaysVisibleParticle(ParticleTypes.CRIT, true, pos.x, pos.y, pos.z,
                            (random.nextDouble() - .5) * .5, random.nextDouble() * .25, (random.nextDouble() - .5) * .5);
                }
            }
            return;
        }
        fired = Util.getMillis();
        weapon = effect.weapon();
        if (weapon == -1) {
            boolean rover = StreakClient.remotePhase().groundControl();
            var sound = RewardSounds.event("drone_fire");
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, rover ? .82f : 1f, .66f));
        }
        if (StreakClient.remotePhase() == RemotePhase.GUNSHIP && weapon >= 0 && weapon < GUNSHIP_SHAKE.length) {
            if (gunshipShots.size() >= 16) gunshipShots.removeFirst();
            gunshipShots.addLast(new GunshipShot(fired, GUNSHIP_SHAKE[weapon], nextKickSide));
            nextKickSide = -nextKickSide;
            float pitch = .97f + level.random.nextFloat() * .06f;
            float volume = switch (weapon) { case 0 -> .40f; case 1 -> .54f; default -> .66f; };
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(
                    RewardSounds.event(RewardSounds.cannonSound(weapon)), pitch, volume));
        }
        if (StreakClient.remotePhase().groundControl()) return;
        var direction = effect.aim().subtract(pos).normalize();
        for (int i = 1; i <= 4; i++) {
            var flash = pos.add(direction.scale(i * .32 + .45));
            level.addAlwaysVisibleParticle(ParticleTypes.FLAME, true, flash.x, flash.y, flash.z,
                    direction.x * .05, direction.y * .05, direction.z * .05);
        }
    }

    static void clear() {
        fired = 0;
        hit = 0;
        gunshipShots.clear();
        nextKickSide = 1;
        lastImpact = null;
        impactVisible = false;
    }

    @SubscribeEvent public static void projectImpact(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        impactVisible = false;
        if (lastImpact == null || Util.getMillis() - hit >= 500 || !DroneCamera.active()) return;
        var delta = lastImpact.subtract(event.getCamera().getPosition());
        var view = new Matrix4f(event.getProjectionMatrix()).mul(event.getPoseStack().last().pose());
        var point = new Vector4f((float) delta.x, (float) delta.y, (float) delta.z, 1).mul(view);
        if (point.w < .05f) return;
        screenX = (1 + point.x / point.w) * .5f;
        screenY = (1 - point.y / point.w) * .5f;
        impactVisible = screenX >= 0 && screenX <= 1 && screenY >= 0 && screenY <= 1;
    }

    private static float pulse() {
        if (fired == 0) return 0;
        return 1 - Mth.clamp((Util.getMillis() - fired) / (weapon == 2 ? 285f : weapon == 1 ? 185f : 96f), 0, 1);
    }

    static float recoil() {
        float amount = pulse();
        return amount * amount * switch (weapon) { case 2 -> .65f; case 1 -> .43f; default -> .22f; };
    }

    static Vec3 gunshipShake() {
        long now = Util.getMillis();
        gunshipShots.removeIf(shot -> now - shot.time() >= shot.shake().settle());
        if (gunshipShots.isEmpty()) return Vec3.ZERO;
        double pitch = 0, yaw = 0, roll = 0;
        for (var shot : gunshipShots) {
            var shake = shot.shake();
            float age = now - shot.time();
            float progress = age / shake.settle();
            float kick = DroneCamera.ease(age / shake.attack())
                    * (1 - DroneCamera.ease((age - shake.attack()) / (shake.settle() - shake.attack())));
            float ringing = Mth.sin(Mth.PI * progress) * (1 - progress);
            float oscillation = Mth.TWO_PI * shake.cycles() * progress;
            pitch += shake.pitch() * (-kick + .18f * ringing * Mth.sin(oscillation));
            yaw += shot.side() * shake.yaw() * ringing * Mth.sin(oscillation);
            roll += shot.side() * shake.roll() * (.45f * kick + .55f * ringing * Mth.cos(oscillation));
        }
        return new Vec3(Mth.clamp(pitch, -1.45, .45), Mth.clamp(yaw, -.65, .65), Mth.clamp(roll, -.72, .72));
    }

    static void draw(GuiGraphics g, int width, int height) {
        float pulse = pulse();
        int x = width / 2, y = height / 2;
        if (pulse > .02f) {
            int flash = Math.round((weapon == 2 ? 33 : weapon == 1 ? 25 : 15) * pulse * pulse);
            g.fillGradient(0, height / 2, width, height, 0x00F5C389, flash << 24 | 0xF5C389);
            int reach = 15 + Math.round((1 - pulse) * (weapon == 2 ? 14 : 8));
            int color = Math.round(190 * pulse) << 24 | 0xFFD89C;
            g.fill(x - reach - 5, y, x - reach, y + 1, color);
            g.fill(x + reach, y, x + reach + 5, y + 1, color);
        }
        float mark = hit == 0 ? 0 : 1 - Mth.clamp((Util.getMillis() - hit) / 500f, 0, 1);
        if (mark <= .03f) return;
        if (impactVisible) {
            x = Math.round(screenX * width);
            y = Math.round(screenY * height);
        }
        if (!contact) {
            if (!impactVisible) return;
            int color = Math.round(215 * mark) << 24 | 0xFFCB99;
            g.renderOutline(x - 3, y - 3, 7, 7, color);
            return;
        }
        int color = Math.round(238 * mark) << 24 | 0xECF5EA;
        for (int a : new int[]{-1, 1}) for (int b : new int[]{-1, 1}) for (int n = 4; n <= 8; n++) {
            g.fill(x + a * n, y + b * n, x + a * n + 1, y + b * n + 1, color);
        }
    }
}
