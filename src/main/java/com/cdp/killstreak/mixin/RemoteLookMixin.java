package com.cdp.killstreak.mixin;

import com.cdp.killstreak.DroneCamera;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
abstract class RemoteLookMixin {
    @Inject(method = {"turn(DD)V", "m_19884_(DD)V"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void killstreak$turnOptic(double yaw, double pitch, CallbackInfo ci) {
        if (DroneCamera.remoteLook((Entity) (Object) this, yaw, pitch)) ci.cancel();
    }
}
