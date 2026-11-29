package com.cdp.killstreak;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

final class MortarTrailParticle extends TextureSheetParticle {
    private static final ResourceLocation[] CAMPFIRE_SPRITES = new ResourceLocation[12];

    static {
        for (int i = 0; i < CAMPFIRE_SPRITES.length; i++) {
            CAMPFIRE_SPRITES[i] = new ResourceLocation("minecraft", "big_smoke_" + i);
        }
    }

    private MortarTrailParticle(ClientLevel level, Vec3 point, TextureAtlas atlas) {
        super(level, point.x, point.y, point.z);
        setSprite(smokeSprite(atlas, random.nextInt(CAMPFIRE_SPRITES.length)));
        quadSize = .36f + random.nextFloat() * .15f;
        lifetime = 30 + random.nextInt(16);
        alpha = .78f;
        oRoll = roll = random.nextFloat() * Mth.TWO_PI;
    }

    static TextureAtlasSprite smokeSprite(TextureAtlas atlas, int index) {
        return atlas.getSprite(CAMPFIRE_SPRITES[index]);
    }

    static void emit(Vec3 from, Vec3 to) {
        var client = Minecraft.getInstance();
        var level = client.level;
        if (level == null || !(client.getTextureManager().getTexture(TextureAtlas.LOCATION_PARTICLES) instanceof TextureAtlas atlas)) return;
        int count = Mth.clamp(Mth.ceil(from.distanceTo(to) / .32), 1, 32);
        for (int i = 0; i < count; i++) {
            var point = from.lerp(to, (i + .5) / count);
            double x = (level.random.nextDouble() - .5) * .12;
            double y = (level.random.nextDouble() - .5) * .12;
            double z = (level.random.nextDouble() - .5) * .12;
            client.particleEngine.add(new MortarTrailParticle(level, point.add(x, y, z), atlas));
        }
    }

    @Override public ParticleRenderType getRenderType() { return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT; }

    @Override public void tick() {
        // Keep the smoke anchored to the arc as it fades. Vanilla campfire smoke drifts even with zero initial speed.
        if (++age >= lifetime) remove();
        else alpha = .78f * Math.min(1f, (lifetime - age) / 18f);
    }
}
