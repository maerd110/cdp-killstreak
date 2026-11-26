package com.cdp.killstreak;

import com.tacz.guns.api.event.common.GunFireEvent;
import com.tacz.guns.api.event.common.GunFireSelectEvent;
import com.tacz.guns.api.event.common.GunMeleeEvent;
import com.tacz.guns.api.event.common.GunReloadEvent;
import com.tacz.guns.api.event.common.GunShootEvent;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;

final class TaczInputGuard {
    private TaczInputGuard() {}

    static void register() {
        var bus = MinecraftForge.EVENT_BUS;
        bus.addListener(EventPriority.HIGHEST, (GunShootEvent event) -> block(event, event.getShooter()));
        bus.addListener(EventPriority.HIGHEST, (GunFireEvent event) -> block(event, event.getShooter()));
        bus.addListener(EventPriority.HIGHEST, (GunReloadEvent event) -> block(event, event.getEntity()));
        bus.addListener(EventPriority.HIGHEST, (GunFireSelectEvent event) -> block(event, event.getShooter()));
        bus.addListener(EventPriority.HIGHEST, (GunMeleeEvent event) -> block(event, event.getShooter()));
    }

    private static void block(Event event, Entity owner) {
        if (event.isCancelable() && RewardControlLock.locked(owner)) event.setCanceled(true);
    }
}
