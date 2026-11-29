package com.cdp.killstreak;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

final class CareSmokeParticle extends TextureSheetParticle {
    private final float opacity;
    private final float spin;

    private CareSmokeParticle(ClientLevel level, Vec3 position, TextureAtlas atlas, boolean ally) {
        super(level, position.x, position.y, position.z);
        setSprite(MortarTrailParticle.smokeSprite(atlas, random.nextInt(12)));
        float tint = .76f + random.nextFloat() * .24f;
        setColor((ally ? .26f : 1f) * tint, (ally ? .52f : .27f) * tint, (ally ? 1f : .23f) * tint);
        hasPhysics = false;
        xd = .011 + (random.nextDouble() - .5) * .018;
        yd = .145 + random.nextDouble() * .035;
        zd = (random.nextDouble() - .5) * .022;
        friction = .995f;
        quadSize = .26f + random.nextFloat() * .11f;
        lifetime = 68 + random.nextInt(24);
        spin = (random.nextFloat() - .5f) * .026f;
        oRoll = roll = random.nextFloat() * Mth.TWO_PI;
        opacity = .54f + random.nextFloat() * .16f;
        alpha = .01f;
    }

    static void emit(Vec3 ground, boolean ally) {
        var client = Minecraft.getInstance();
        var level = client.level;
        if (level == null || !(client.getTextureManager().getTexture(TextureAtlas.LOCATION_PARTICLES) instanceof TextureAtlas atlas)) return;
        for (int i = 0; i < 6; i++) {
            double x = (level.random.nextDouble() - .5) * .31;
            double y = .17 + level.random.nextDouble() * .25;
            double z = (level.random.nextDouble() - .5) * .31;
            client.particleEngine.add(new CareSmokeParticle(level, ground.add(x, y, z), atlas, ally));
        }
    }

    @Override public ParticleRenderType getRenderType() { return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT; }

    @Override public float getQuadSize(float partial) {
        return quadSize * (1 + 1.85f * (age + partial) / lifetime);
    }

    @Override public void tick() {
        super.tick();
        oRoll = roll;
        roll += spin;
        alpha = opacity * Math.min(1, age / 7f) * Math.min(1, (lifetime - age) / 32f);
    }
}
