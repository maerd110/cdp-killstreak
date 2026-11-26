package com.cdp.killstreak.mixin;

import com.cdp.codpattern.config.backpack.BackpackConfig;
import com.cdp.codpattern.network.CloneBackpackPacket;
import com.cdp.killstreak.BackpackRewardData;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = CloneBackpackPacket.class, remap = false)
abstract class CloneBackpackMixin {
    @Shadow @Final private int sourceId;

    @Redirect(method = "lambda$handle$0", at = @At(value = "INVOKE", target =
            "Lcom/cdp/codpattern/config/backpack/BackpackConfig$PlayerBackpackData;addBackpack(ILcom/cdp/codpattern/config/backpack/BackpackConfig$Backpack;)Z"))
    private boolean copyRewards(BackpackConfig.PlayerBackpackData data, int id, BackpackConfig.Backpack copy) {
        var original = (BackpackRewardData) data.getBackpacks_MAP().get(sourceId);
        ((BackpackRewardData) copy).killstreak$setSlots(original.killstreak$getSlots());
        return data.addBackpack(id, copy);
    }
}
