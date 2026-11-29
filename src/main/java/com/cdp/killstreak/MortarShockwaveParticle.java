package com.cdp.killstreak;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

final class MortarShockwaveParticle extends TextureSheetParticle {
    private static final int SEGMENTS = 60;
    private static final int RADIUS = 35;
    private static final double STEP_LENGTH = .5;
    private static final int TOTAL_STEPS = (int) (RADIUS / STEP_LENGTH);
    private static final int FAST_TICKS = 8;
    private static final int FAST_STEPS = 6;
    private static final int SLOW_STEPS = FAST_STEPS / 2;
    private static final int TRAVEL_TICKS = FAST_TICKS + Mth.ceil((TOTAL_STEPS - FAST_TICKS * FAST_STEPS) / (double) SLOW_STEPS);
    private final double stepX, stepZ;
    private final int dustStep;
    private final TextureAtlas atlas;
    private int stepsTaken;

    private MortarShockwaveParticle(ClientLevel level, Vec3 center, double angle, TextureAtlas atlas) {
        super(level, center.x, center.y + .12, center.z);
        this.atlas = atlas;
        // Outer rings cover more ground. Weight the deposit radius by area.
        dustStep = (int) (Math.sqrt(random.nextDouble()) * TOTAL_STEPS);
        stepX = Math.cos(angle) * STEP_LENGTH;
        stepZ = Math.sin(angle) * STEP_LENGTH;
        setSprite(MortarTrailParticle.smokeSprite(atlas, random.nextInt(12)));
        setColor(.84f, .81f, .74f);
        quadSize = .36f + random.nextFloat() * .14f;
        oRoll = roll = random.nextFloat() * Mth.TWO_PI;
        alpha = .80f;
        lifetime = TRAVEL_TICKS + 1;
    }

    static void emit(Vec3 center) {
        var client = Minecraft.getInstance();
        var level = client.level;
        if (level == null || !(client.getTextureManager().getTexture(TextureAtlas.LOCATION_PARTICLES) instanceof TextureAtlas atlas)) return;
        double phase = level.random.nextDouble() * Mth.TWO_PI;
        for (int i = 0; i < SEGMENTS; i++) {
            double angle = phase + Mth.TWO_PI * (i + level.random.nextDouble() * .25) / SEGMENTS;
            client.particleEngine.add(new MortarShockwaveParticle(level, center, angle, atlas));
        }
    }

    @Override public ParticleRenderType getRenderType() { return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT; }

    @Override public void render(VertexConsumer vertices, Camera camera, float partialTick) {
        float progress = age == 0 ? 0f : (age - 1 + partialTick) / TRAVEL_TICKS;
        alpha = .80f * (1f - progress * progress * (3f - 2f * progress));
        super.render(vertices, camera, partialTick);
    }

    @Override public void tick() {
        xo = x;
        yo = y;
        zo = z;
        if (++age >= lifetime) {
            remove();
            return;
        }
        var player = Minecraft.getInstance().player;
        if (player == null) {
            remove();
            return;
        }
        int steps = Math.min(age <= FAST_TICKS ? FAST_STEPS : SLOW_STEPS, TOTAL_STEPS - stepsTaken);
        for (int i = 0; i < steps; i++, stepsTaken++) {
            double nextX = x + stepX, nextZ = z + stepZ;
            var hit = level.clip(new ClipContext(new Vec3(nextX, y + 1, nextZ), new Vec3(nextX, y - 1.5, nextZ),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
            if (hit.getType() != HitResult.Type.BLOCK || hit.isInside() || hit.getDirection() != Direction.UP) {
                remove();
                return;
            }
            setPos(nextX, hit.getLocation().y + .16, nextZ);
            if (stepsTaken == dustStep) {
                Minecraft.getInstance().particleEngine.add(new ResidualDust(level, x, y, z, atlas));
            }
        }
        quadSize += .75f * steps / TOTAL_STEPS;
    }

    private static final class ResidualDust extends TextureSheetParticle {
        ResidualDust(ClientLevel level, double x, double y, double z, TextureAtlas atlas) {
            super(level, x, y, z);
            setSprite(MortarTrailParticle.smokeSprite(atlas, random.nextInt(12)));
            setColor(.78f, .75f, .69f);
            quadSize = .32f + random.nextFloat() * .20f;
            oRoll = roll = random.nextFloat() * Mth.TWO_PI;
            alpha = .42f;
            lifetime = 22 + random.nextInt(15);
        }

        @Override public ParticleRenderType getRenderType() { return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT; }

        @Override public void tick() {
            yo = y;
            if (++age >= lifetime) {
                remove();
                return;
            }
            setPos(x, y + .008, z);
            quadSize += .009f;
            float progress = (float) age / lifetime;
            alpha = .42f * (1f - progress * progress * (3f - 2f * progress));
        }
    }
}
