package com.cdp.killstreak.mixin;

import com.tacz.guns.entity.EntityKineticBullet;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = EntityKineticBullet.class, remap = false)
public interface TaczBulletAccess {
    @Accessor("ammoId") void killstreak$setAmmo(ResourceLocation ammo);
    @Accessor("gunId") void killstreak$setGun(ResourceLocation gun);
    @Accessor("gunDisplayId") void killstreak$setDisplay(ResourceLocation display);
    @Accessor("isTracerAmmo") void killstreak$setTracer(boolean tracer);
    @Accessor("friction") void killstreak$setFriction(float friction);
    @Accessor("life") void killstreak$setLife(int ticks);
}
