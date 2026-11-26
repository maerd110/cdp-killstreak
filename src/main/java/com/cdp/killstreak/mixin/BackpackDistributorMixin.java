package com.cdp.killstreak.mixin;

import com.cdp.codpattern.app.backpack.service.BackpackDistributor;
import com.cdp.killstreak.StreakService;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = BackpackDistributor.class, remap = false)
abstract class BackpackDistributorMixin {
    @Inject(method = "distributeBackpackItems(Lnet/minecraft/server/level/ServerPlayer;ZZ)V", at = @At("TAIL"))
    private static void applyKillstreaks(ServerPlayer player, boolean force, boolean notify, CallbackInfo info) {
        StreakService.backpackApplied(player);
    }
}
