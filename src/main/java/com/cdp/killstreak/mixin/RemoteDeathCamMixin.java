package com.cdp.killstreak.mixin;

import com.cdp.killstreak.DroneCamera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.cdp.codpattern.client.state.ClientMatchStateStore", remap = false)
abstract class RemoteDeathCamMixin {
    @Inject(method = "isDeathCamViewLocked", at = @At("HEAD"), cancellable = true, require = 0)
    private void killstreak$allowRemoteLook(CallbackInfoReturnable<Boolean> result) {
        if (DroneCamera.ownsView()) result.setReturnValue(false);
    }
}
