package com.cdp.killstreak;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

import java.util.concurrent.ThreadLocalRandom;

@Mod.EventBusSubscriber(modid = KillstreakMod.ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class MortarShakeWave {
    private static final int MIN_MS = 1500, MAX_MS = 2500;
    private static final int NOISE_START_MS = 25, NOISE_STEP_MS = 55;
    private static final MortarShakeWave[] waves = new MortarShakeWave[96];

    final int durationMs;
    final float[] kick, pitch, yaw, roll;

    private MortarShakeWave(int durationMs, ThreadLocalRandom random) {
        this.durationMs = durationMs;
        kick = new float[durationMs + 1];
        pitch = new float[durationMs + 1];
        yaw = new float[durationMs + 1];
        roll = new float[durationMs + 1];
        double rate = random.nextDouble(1, 3);
        double tailOffset = random.nextDouble(-40, 40);
        var noise = new Vec3[durationMs / NOISE_STEP_MS + 2];
        noise[0] = Vec3.ZERO;
        for (int i = 1; i < noise.length; i++) {
            noise[i] = new Vec3(random.nextDouble(-1, 1), random.nextDouble(-1, 1), random.nextDouble(-1, 1));
        }

        // Store millisecond samples, matching the render clock. The last sample stays exactly zero.
        for (int ms = 0; ms < durationMs; ms++) {
            double age = Math.max(0, ms - NOISE_START_MS);
            double damping = 1 / (1 + rate * age / 75);
            double decay = (1 - (double) ms / durationMs) * (.4 + .6 * Math.exp(-ms / 210.0));
            double blend = Mth.clamp((ms - (durationMs - 1350)) / 350.0, 0, 1);
            double pulse = Math.max(0, Math.cos((ms - durationMs + tailOffset) * 2 * Math.PI / 410));
            double tail = Mth.lerp(blend * blend * (3 - 2 * blend), 1, .1 * pulse * pulse);
            double envelope = Math.min(1, ms / 6.0) * decay * damping * tail;
            double osc = Math.cos(2.5 * Math.PI * ms / 440);
            kick[ms] = (float) (envelope * osc * Math.abs(osc) * (osc < 0 ? .48 : .80));

            double sample = age / NOISE_STEP_MS;
            int index = (int) sample;
            double f = sample - index;
            double weight = f * f * (3 - 2 * f);
            Vec3 a = noise[index], b = noise[index + 1];
            pitch[ms] = (float) (1.35 * envelope * Mth.lerp(weight, a.x, b.x));
            yaw[ms] = (float) (1.05 * envelope * Mth.lerp(weight, a.y, b.y));
            roll[ms] = (float) (.90 * envelope * Mth.lerp(weight, a.z, b.z));
        }
    }

    @SubscribeEvent
    public static void prepare(FMLClientSetupEvent event) {
        var random = ThreadLocalRandom.current();
        for (int i = 0; i < waves.length; i++) {
            int duration = MIN_MS + (MAX_MS - MIN_MS) * i / (waves.length - 1);
            waves[i] = new MortarShakeWave(duration, random);
        }
    }

    static MortarShakeWave pick() {
        return waves[ThreadLocalRandom.current().nextInt(waves.length)];
    }
}
