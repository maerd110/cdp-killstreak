package com.cdp.killstreak;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashSet;
import java.util.Set;

/** Weapons and interactions are disabled while a reward occupies the operator's hands or camera. */
@Mod.EventBusSubscriber(modid = KillstreakMod.ID)
public final class RewardControlLock {
    private static final Set<ServerPlayer> OPERATORS = new HashSet<>();

    private RewardControlLock() {}

    static void acquire(ServerPlayer player, boolean locksMovement) {
        OPERATORS.add(player);
        player.stopUsingItem();
        if (locksMovement) player.setSprinting(false);
    }

    static void release(ServerPlayer player) { OPERATORS.remove(player); }

    static boolean locked(Entity actor) {
        if (actor instanceof ServerPlayer player) return OPERATORS.contains(player);
        return actor != null && actor.level().isClientSide && ClientRewardInput.locksLocalPlayer(actor);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onInteract(PlayerInteractEvent event) {
        if (event.isCancelable() && locked(event.getEntity())) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttack(AttackEntityEvent event) {
        if (locked(event.getEntity())) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onUse(LivingEntityUseItemEvent.Start event) {
        if (locked(event.getEntity())) event.setCanceled(true);
    }
}
