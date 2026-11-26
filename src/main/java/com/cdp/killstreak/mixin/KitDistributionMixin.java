package com.cdp.killstreak.mixin;

import com.cdp.codpattern.app.tdm.service.KitDistributionService;
import com.cdp.killstreak.StreakService;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = KitDistributionService.class, remap = false)
abstract class KitDistributionMixin {
    @Inject(method = "distributePlayerKits(Lnet/minecraft/server/level/ServerPlayer;Z)V", at = @At("TAIL"))
    private static void applyKillstreaks(ServerPlayer player, boolean notify, CallbackInfo info) {
        StreakService.backpackApplied(player);
    }
}
