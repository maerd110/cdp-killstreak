package com.cdp.killstreak.mixin;

import com.cdp.codpattern.config.backpack.BackpackConfig;
import com.cdp.killstreak.BackpackRewardData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import java.util.List;

@Mixin(value = BackpackConfig.Backpack.class, remap = false)
abstract class BackpackMixin implements BackpackRewardData {
    @Unique private List<String> cdpKillstreakSlots;

    @Override public List<String> killstreak$getSlots() { return cdpKillstreakSlots; }
    @Override public void killstreak$setSlots(List<String> slots) { cdpKillstreakSlots = slots; }
}
