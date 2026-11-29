package com.cdp.killstreak;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

final class StreakRewards {
    static final Reward BOMB_DRONE = new Reward(KillstreakMod.id("bomb_drone"), KillstreakConfig.DRONE_KILLS::get,
            StreakService::launchDrone, RewardPresentation.QUADCOPTER, KillstreakConfig.DRONE_SETTINGS, KillstreakConfig.BOMB_ENABLED::get);
    static final Reward UAV = new Reward(KillstreakMod.id("uav"), KillstreakConfig.UAV_KILLS::get,
            UavService::launch, RewardPresentation.RADIO, KillstreakConfig.UAV_SETTINGS, KillstreakConfig.UAV_ENABLED::get);
    static final Reward COUNTER_UAV = new Reward(KillstreakMod.id("counter_uav"), KillstreakConfig.COUNTER_UAV_KILLS::get,
            UavService::launchCounter, RewardPresentation.RADIO, KillstreakConfig.COUNTER_UAV_SETTINGS, KillstreakConfig.COUNTER_ENABLED::get);
    static final Reward MISSILE = new Reward(KillstreakMod.id("air_to_ground_missile"), KillstreakConfig.MISSILE_KILLS::get,
            StreakService::launchMissile, RewardPresentation.TABLET, KillstreakConfig.MISSILE_SETTINGS, KillstreakConfig.MISSILE_ENABLED::get);
    static final Reward ATTACK_DRONE = new Reward(KillstreakMod.id("attack_drone"), KillstreakConfig.ATTACK_KILLS::get,
            StreakService::launchAttackDrone, RewardPresentation.QUADCOPTER, KillstreakConfig.ATTACK_SETTINGS, KillstreakConfig.ATTACK_ENABLED::get);
    static final Reward MORTAR = new Reward(KillstreakMod.id("cluster_mortar"), KillstreakConfig.MORTAR_KILLS::get,
            SupportService::mortar, RewardPresentation.GUIDE, KillstreakConfig.MORTAR_SETTINGS, KillstreakConfig.MORTAR_ENABLED::get);
    static final Reward HELICOPTER = new Reward(KillstreakMod.id("attack_helicopter"), KillstreakConfig.HELICOPTER_KILLS::get,
            SupportService::helicopter, RewardPresentation.RADIO, KillstreakConfig.HELICOPTER_SETTINGS, KillstreakConfig.HELICOPTER_ENABLED::get);
    static final Reward GUNSHIP = new Reward(KillstreakMod.id("gunship"), KillstreakConfig.GUNSHIP_KILLS::get,
            StreakService::launchGunship, RewardPresentation.GUNSHIP, KillstreakConfig.GUNSHIP_SETTINGS, KillstreakConfig.GUNSHIP_ENABLED::get);
    static final Reward ROVER = new Reward(KillstreakMod.id("rover"), KillstreakConfig.ROVER_KILLS::get,
            StreakService::launchRover, RewardPresentation.TABLET, KillstreakConfig.ROVER_SETTINGS, KillstreakConfig.ROVER_ENABLED::get);
    static final Reward CARE_PACKAGE = new Reward(KillstreakMod.id("care_package"), KillstreakConfig.CARE_PACKAGE_KILLS::get,
            CarePackageService::throwMarker, RewardPresentation.MARKER, KillstreakConfig.CARE_PACKAGE_SETTINGS,
            KillstreakConfig.CARE_PACKAGE_ENABLED::get);
    static final List<Reward> ALL = List.of(BOMB_DRONE, UAV, COUNTER_UAV, MISSILE, ATTACK_DRONE, MORTAR, HELICOPTER,
            GUNSHIP, ROVER, CARE_PACKAGE);

    private StreakRewards() {}

    static Optional<Reward> byId(String id) {
        return ALL.stream().filter(reward -> reward.id().toString().equals(id)).findFirst();
    }

    static List<StreakNetwork.Choice> choices() {
        return ALL.stream().map(reward -> new StreakNetwork.Choice(reward.id().toString(), reward.threshold().getAsInt(), reward.enabled())).toList();
    }

    record Reward(ResourceLocation id, IntSupplier threshold, Activation activation, RewardPresentation presentation,
                  List<KillstreakConfig.Setting> settings, BooleanSupplier allowed) {
        boolean enabled() { return allowed.getAsBoolean(); }
    }

    @FunctionalInterface
    interface Activation {
        boolean activate(ServerPlayer player, StreakService.Match match, int slot);
    }
}
