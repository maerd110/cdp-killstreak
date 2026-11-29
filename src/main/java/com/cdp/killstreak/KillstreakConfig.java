package com.cdp.killstreak;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import com.electronwill.nightconfig.core.io.WritingMode;
import com.electronwill.nightconfig.toml.TomlFormat;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.event.config.ModConfigEvent;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;

final class KillstreakConfig {
    static final List<Integer> TIERS = List.of(3, 5, 7, 9, 11, 13);
    static final ForgeConfigSpec.ConfigValue<Integer> CARE_PACKAGE_KILLS;
    static final ForgeConfigSpec.BooleanValue CARE_PACKAGE_ENABLED;
    static final List<Setting> CARE_PACKAGE_SETTINGS;
    static final ForgeConfigSpec SPEC;
    private static volatile CommentedFileConfig settingsFile;
    static final ForgeConfigSpec.ConfigValue<Integer> DRONE_KILLS;
    static final ForgeConfigSpec.DoubleValue DRONE_DAMAGE;
    static final ForgeConfigSpec.DoubleValue DRONE_RADIUS;
    static final ForgeConfigSpec.IntValue DRONE_SECONDS;
    static final List<Setting> DRONE_SETTINGS;
    static final ForgeConfigSpec.ConfigValue<Integer> UAV_KILLS;
    static final ForgeConfigSpec.IntValue UAV_SECONDS;
    static final ForgeConfigSpec.IntValue UAV_SWEEP;
    static final ForgeConfigSpec.IntValue UAV_HEIGHT;
    static final ForgeConfigSpec.IntValue UAV_HEALTH;
    static final List<Setting> UAV_SETTINGS;
    static final ForgeConfigSpec.ConfigValue<Integer> COUNTER_UAV_KILLS;
    static final ForgeConfigSpec.IntValue COUNTER_UAV_SECONDS;
    static final ForgeConfigSpec.IntValue COUNTER_UAV_HEIGHT;
    static final ForgeConfigSpec.IntValue COUNTER_UAV_HEALTH;
    static final List<Setting> COUNTER_UAV_SETTINGS;
    static final ForgeConfigSpec.ConfigValue<Integer> MISSILE_KILLS;
    static final ForgeConfigSpec.DoubleValue MISSILE_DAMAGE;
    static final ForgeConfigSpec.DoubleValue MISSILE_RADIUS;
    static final ForgeConfigSpec.IntValue MISSILE_SECONDS;
    static final List<Setting> MISSILE_SETTINGS;
    static final ForgeConfigSpec.IntValue ATTACK_SECONDS, ATTACK_AMMO;
    static final ForgeConfigSpec.ConfigValue<Integer> ATTACK_KILLS;
    static final ForgeConfigSpec.DoubleValue ATTACK_DAMAGE;
    static final List<Setting> ATTACK_SETTINGS;
    static final List<Setting> ROVER_SETTINGS;
    static final ForgeConfigSpec.ConfigValue<Integer> ROVER_KILLS;
    static final ForgeConfigSpec.IntValue ROVER_SECONDS, ROVER_HEALTH, ROVER_AMMO;
    static final ForgeConfigSpec.DoubleValue ROVER_DAMAGE;
    static final ForgeConfigSpec.BooleanValue ROVER_ENABLED;
    private static final ForgeConfigSpec.BooleanValue MORTAR_RADIUS_MIGRATED;
    static final List<Setting> MORTAR_SETTINGS, HELICOPTER_SETTINGS, GUNSHIP_SETTINGS;
    static final ForgeConfigSpec.BooleanValue BOMB_ENABLED, UAV_ENABLED, COUNTER_ENABLED, MISSILE_ENABLED, ATTACK_ENABLED;
    static final ForgeConfigSpec.BooleanValue MORTAR_ENABLED, HELICOPTER_ENABLED, GUNSHIP_ENABLED;
    static final ForgeConfigSpec.ConfigValue<Integer> MORTAR_KILLS, HELICOPTER_KILLS, HELICOPTER_SECONDS,
            GUNSHIP_KILLS, GUNSHIP_SECONDS;
    static final ForgeConfigSpec.DoubleValue MORTAR_RADIUS, MORTAR_LETHAL_RADIUS, MORTAR_DAMAGE, HELICOPTER_DAMAGE;
    private static final double MAX_MORTAR_RADIUS = 30, MAX_MORTAR_DAMAGE = 200;
    static final ForgeConfigSpec.IntValue DRONE_HEIGHT, ATTACK_HEIGHT, MISSILE_HEIGHT, HELICOPTER_HEIGHT, GUNSHIP_HEIGHT;
    static final ForgeConfigSpec.IntValue DRONE_HEALTH, ATTACK_HEALTH, HELICOPTER_HEALTH, GUNSHIP_HEALTH;
    static final ForgeConfigSpec.DoubleValue CANNON_25_DAMAGE, CANNON_40_DAMAGE, CANNON_105_DAMAGE;
    static final ForgeConfigSpec.DoubleValue CANNON_25_RADIUS, CANNON_40_RADIUS, CANNON_105_RADIUS;

    static {
        var builder = new ForgeConfigSpec.Builder();
        DRONE_KILLS = builder.comment("Enemy player eliminations in one life required to earn a bomb drone.")
                .define("bombDrone.killsRequired", 5, value -> value instanceof Integer kills && TIERS.contains(kills));
        DRONE_DAMAGE = builder.comment("Blast damage at the center in health points (2 points = 1 heart).")
                .defineInRange("bombDrone.damage", 24.0, 0.0, 128.0);
        DRONE_RADIUS = builder.comment("Blast radius in blocks.").defineInRange("bombDrone.radius", 5.0, 0.5, 24.0);
        DRONE_SECONDS = builder.comment("Maximum flight duration in seconds.").defineInRange("bombDrone.flightSeconds", 20, 1, 90);
        UAV_KILLS = builder.comment("Enemy player eliminations in one life required to earn a UAV.")
                .define("uav.killsRequired", 3, value -> value instanceof Integer kills && TIERS.contains(kills));
        UAV_SECONDS = builder.comment("Team radar duration in seconds.").defineInRange("uav.flightSeconds", 30, 5, 120);
        UAV_SWEEP = builder.comment("Time between scans in seconds.").defineInRange("uav.sweepSeconds", 4, 1, 15);
        UAV_HEIGHT = builder.comment("Desired patrol height above the launch player's feet, in blocks.")
                .defineInRange("uav.flightHeight", 16, 4, 64);
        UAV_HEALTH = builder.comment("Aircraft maximum health points.").defineInRange("uav.health", 30, 1, 200);
        COUNTER_UAV_KILLS = builder.comment("Enemy player eliminations in one life required to earn a Counter UAV.")
                .define("counterUav.killsRequired", 7, value -> value instanceof Integer kills && TIERS.contains(kills));
        COUNTER_UAV_SECONDS = builder.comment("Enemy radar disruption duration in seconds.")
                .defineInRange("counterUav.flightSeconds", 25, 5, 120);
        COUNTER_UAV_HEIGHT = builder.comment("Desired patrol height above the launch player's feet, in blocks.")
                .defineInRange("counterUav.flightHeight", 16, 4, 64);
        COUNTER_UAV_HEALTH = builder.comment("Aircraft maximum health points.").defineInRange("counterUav.health", 30, 1, 200);
        MISSILE_KILLS = builder.comment("Enemy player eliminations in one life required to earn an air-to-ground missile.")
                .define("missile.killsRequired", 9, value -> value instanceof Integer kills && TIERS.contains(kills));
        MISSILE_DAMAGE = builder.comment("Blast damage at the point of impact, in health points.")
                .defineInRange("missile.damage", 36.0, 0.0, 128.0);
        MISSILE_RADIUS = builder.comment("Blast radius in blocks.").defineInRange("missile.radius", 7.0, 0.5, 24.0);
        MISSILE_SECONDS = builder.comment("Maximum flight duration after release, in seconds.")
                .defineInRange("missile.flightSeconds", 5, 2, 15);
        ATTACK_KILLS = builder.define("attackDrone.killsRequired", 11, value -> value instanceof Integer kills && TIERS.contains(kills));
        ATTACK_SECONDS = builder.defineInRange("attackDrone.flightSeconds", 25, 1, 90);
        ATTACK_AMMO = builder.defineInRange("attackDrone.ammo", 40, 1, 200);
        ATTACK_DAMAGE = builder.defineInRange("attackDrone.damage", 6.0, 1.0, 40.0);
        BOMB_ENABLED = builder.define("bombDrone.enabled", true);
        UAV_ENABLED = builder.define("uav.enabled", true);
        COUNTER_ENABLED = builder.define("counterUav.enabled", true);
        MISSILE_ENABLED = builder.define("missile.enabled", true);
        ATTACK_ENABLED = builder.define("attackDrone.enabled", true);
        CARE_PACKAGE_KILLS = tier(builder, "carePackage", 5);
        CARE_PACKAGE_ENABLED = builder.define("carePackage.enabled", true);
        CARE_PACKAGE_SETTINGS = List.of(new Setting("kills", 3, 13, true, CARE_PACKAGE_KILLS));
        MORTAR_KILLS = tier(builder, "clusterMortar", 7);
        MORTAR_RADIUS = builder.comment("Ground impact damage radius in blocks.")
                .defineInRange("clusterMortar.radius", 9.0, 2.0, MAX_MORTAR_RADIUS);
        MORTAR_RADIUS_MIGRATED = builder.define("clusterMortar.radiusDefaultsUpdated", false);
        MORTAR_LETHAL_RADIUS = builder.comment("Lethal radius in blocks, limited to the damage radius. Set to 0 to disable.")
                .defineInRange("clusterMortar.lethalRadius", 4.0, 0.0, MAX_MORTAR_RADIUS);
        MORTAR_DAMAGE = builder.comment("Damage just outside the lethal radius in health points, falling to zero at the damage radius.")
                .defineInRange("clusterMortar.damage", 14.0, 1.0, MAX_MORTAR_DAMAGE);
        MORTAR_ENABLED = builder.define("clusterMortar.enabled", true);
        HELICOPTER_KILLS = tier(builder, "attackHelicopter", 11);
        HELICOPTER_SECONDS = builder.defineInRange("attackHelicopter.flightSeconds", 28, 5, 90);
        HELICOPTER_DAMAGE = builder.defineInRange("attackHelicopter.damage", 5.0, 1.0, 20.0);
        HELICOPTER_ENABLED = builder.define("attackHelicopter.enabled", true);
        GUNSHIP_KILLS = tier(builder, "gunship", 13);
        GUNSHIP_SECONDS = builder.defineInRange("gunship.flightSeconds", 32, 10, 90);
        GUNSHIP_ENABLED = builder.define("gunship.enabled", true);
        DRONE_HEIGHT = builder.defineInRange("bombDrone.flightCeiling", 32, 4, 96);
        ATTACK_HEIGHT = builder.defineInRange("attackDrone.flightCeiling", 48, 4, 96);
        MISSILE_HEIGHT = builder.defineInRange("missile.cruiseHeight", 74, 24, 220);
        HELICOPTER_HEIGHT = builder.defineInRange("attackHelicopter.hoverHeight", 24, 6, 100);
        GUNSHIP_HEIGHT = builder.defineInRange("gunship.cruiseHeight", 160, 40, 280);
        DRONE_HEALTH = builder.defineInRange("bombDrone.health", 8, 1, 200);
        ATTACK_HEALTH = builder.defineInRange("attackDrone.health", 8, 1, 200);
        HELICOPTER_HEALTH = builder.defineInRange("attackHelicopter.health", 54, 1, 300);
        GUNSHIP_HEALTH = builder.defineInRange("gunship.health", 90, 1, 500);
        CANNON_25_DAMAGE = builder.defineInRange("gunship.damage25", 4.0, 0.0, 128.0);
        CANNON_40_DAMAGE = builder.defineInRange("gunship.damage40", 10.0, 0.0, 128.0);
        CANNON_105_DAMAGE = builder.defineInRange("gunship.damage105", 30.0, 0.0, 128.0);
        CANNON_25_RADIUS = builder.defineInRange("gunship.radius25", 0.0, 0.0, 24.0);
        CANNON_40_RADIUS = builder.defineInRange("gunship.radius40", 2.7, 0.0, 24.0);
        CANNON_105_RADIUS = builder.defineInRange("gunship.radius105", 6.0, 0.0, 24.0);
        ROVER_KILLS = tier(builder, "rover", 9);
        ROVER_SECONDS = builder.defineInRange("rover.controlSeconds", 30, 5, 90);
        ROVER_HEALTH = builder.defineInRange("rover.health", 24, 1, 200);
        ROVER_AMMO = builder.defineInRange("rover.ammo", 80, 1, 300);
        ROVER_DAMAGE = builder.defineInRange("rover.damage", 5.0, 1.0, 40.0);
        ROVER_ENABLED = builder.define("rover.enabled", true);
        SPEC = builder.build();
        ROVER_SETTINGS = List.of(new Setting("kills", 3, 13, true, ROVER_KILLS),
                new Setting("seconds", 5, 90, true, ROVER_SECONDS),
                new Setting("ammo", 1, 300, true, ROVER_AMMO),
                new Setting("damage", 1, 40, false, ROVER_DAMAGE),
                new Setting("health", 1, 200, true, ROVER_HEALTH));
        DRONE_SETTINGS = List.of(
                new Setting("kills", 3, 13, true, DRONE_KILLS),
                new Setting("damage", 0, 128, false, DRONE_DAMAGE),
                new Setting("radius", 0.5, 24, false, DRONE_RADIUS),
                new Setting("seconds", 1, 90, true, DRONE_SECONDS),
                new Setting("ceiling", 4, 96, true, DRONE_HEIGHT), new Setting("health", 1, 200, true, DRONE_HEALTH));
        UAV_SETTINGS = List.of(
                new Setting("kills", 3, 13, true, UAV_KILLS),
                new Setting("seconds", 5, 120, true, UAV_SECONDS),
                new Setting("sweep", 1, 15, true, UAV_SWEEP),
                new Setting("height", 4, 64, true, UAV_HEIGHT),
                new Setting("health", 1, 200, true, UAV_HEALTH));
        COUNTER_UAV_SETTINGS = List.of(
                new Setting("kills", 3, 13, true, COUNTER_UAV_KILLS),
                new Setting("seconds", 5, 120, true, COUNTER_UAV_SECONDS),
                new Setting("height", 4, 64, true, COUNTER_UAV_HEIGHT),
                new Setting("health", 1, 200, true, COUNTER_UAV_HEALTH));
        MISSILE_SETTINGS = List.of(
                new Setting("kills", 3, 13, true, MISSILE_KILLS),
                new Setting("damage", 0, 128, false, MISSILE_DAMAGE),
                new Setting("radius", 0.5, 24, false, MISSILE_RADIUS),
                new Setting("seconds", 2, 15, true, MISSILE_SECONDS),
                new Setting("cruise_height", 24, 220, true, MISSILE_HEIGHT));
        ATTACK_SETTINGS = List.of(new Setting("kills", 3, 13, true, ATTACK_KILLS),
                new Setting("damage", 1, 40, false, ATTACK_DAMAGE),
                new Setting("seconds", 1, 90, true, ATTACK_SECONDS),
                new Setting("ammo", 1, 200, true, ATTACK_AMMO),
                new Setting("ceiling", 4, 96, true, ATTACK_HEIGHT), new Setting("health", 1, 200, true, ATTACK_HEALTH));
        MORTAR_SETTINGS = List.of(new Setting("kills", 3, 13, true, MORTAR_KILLS),
                new Setting("radius", 2, MAX_MORTAR_RADIUS, false, MORTAR_RADIUS),
                new Setting("lethal_radius", 0, MAX_MORTAR_RADIUS, false, MORTAR_LETHAL_RADIUS),
                new Setting("mortar_outer_damage", 1, MAX_MORTAR_DAMAGE, false, MORTAR_DAMAGE));
        HELICOPTER_SETTINGS = List.of(new Setting("kills", 3, 13, true, HELICOPTER_KILLS),
                new Setting("seconds", 5, 90, true, HELICOPTER_SECONDS), new Setting("damage", 1, 20, false, HELICOPTER_DAMAGE),
                new Setting("hover_height", 6, 100, true, HELICOPTER_HEIGHT), new Setting("health", 1, 300, true, HELICOPTER_HEALTH));
        GUNSHIP_SETTINGS = List.of(new Setting("kills", 3, 13, true, GUNSHIP_KILLS),
                new Setting("seconds", 10, 90, true, GUNSHIP_SECONDS), new Setting("cruise_height", 40, 280, true, GUNSHIP_HEIGHT),
                new Setting("health", 1, 500, true, GUNSHIP_HEALTH),
                new Setting("damage_25", 0, 128, false, CANNON_25_DAMAGE), new Setting("radius_25", 0, 24, false, CANNON_25_RADIUS),
                new Setting("damage_40", 0, 128, false, CANNON_40_DAMAGE), new Setting("radius_40", 0, 24, false, CANNON_40_RADIUS),
                new Setting("damage_105", 0, 128, false, CANNON_105_DAMAGE), new Setting("radius_105", 0, 24, false, CANNON_105_RADIUS));
    }

    private static ForgeConfigSpec.ConfigValue<Integer> tier(ForgeConfigSpec.Builder builder, String section, int value) {
        return builder.define(section + ".killsRequired", value, number -> number instanceof Integer kills && TIERS.contains(kills));
    }

    private KillstreakConfig() {}

    static void loaded(ModConfigEvent.Loading event) {
        if (event.getConfig().getSpec() == SPEC && event.getConfig().getConfigData() instanceof CommentedFileConfig file) {
            settingsFile = file;
            if (!MORTAR_RADIUS_MIGRATED.get()) {
                if (MORTAR_RADIUS.get() == 7.0) MORTAR_RADIUS.set(MORTAR_RADIUS.getDefault());
                MORTAR_RADIUS_MIGRATED.set(true);
                file.save();
            }
        }
    }

    static void unloaded(ModConfigEvent.Unloading event) {
        if (event.getConfig().getSpec() == SPEC) settingsFile = null;
    }

    static void save(List<Setting> fields, List<Double> values, boolean enabled) throws IOException {
        var root = settingsFile;
        if (root == null) throw new IllegalStateException("Reward configuration is not loaded");
        String section = fields.get(0).config().getPath().get(0);
        CommentedConfig previous = root.get(section);
        var updated = CommentedConfig.copy(previous, LinkedHashMap::new);
        updated.set("enabled", enabled);
        for (int i = 0; i < fields.size(); i++) {
            var field = fields.get(i);
            String key = field.config().getPath().get(1);
            if (field.integer()) updated.set(key, values.get(i).intValue());
            else updated.set(key, values.get(i));
        }
        var snapshot = CommentedConfig.copy(root, LinkedHashMap::new);
        snapshot.set(section, updated);
        var target = root.getNioPath().toAbsolutePath();
        var temporary = Files.createTempFile(target.getParent(), "cdp-killstreak-", ".tmp");
        try {
            // Forge watches the TOML file. Publish the complete replacement before reloading it.
            TomlFormat.instance().createWriter().write(snapshot, temporary, WritingMode.REPLACE);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
            root.load();
            SPEC.afterReload();
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    record Setting(String key, double min, double max, boolean integer, ForgeConfigSpec.ConfigValue<? extends Number> config) {
        double value() { return config.get().doubleValue(); }
        boolean valid(double number) {
            return Double.isFinite(number) && number >= min && number <= max && (!integer || number == Math.rint(number))
                    && (!key.equals("kills") || TIERS.contains((int) number));
        }
    }
}
