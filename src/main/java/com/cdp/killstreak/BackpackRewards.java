package com.cdp.killstreak;

import com.cdp.codpattern.config.backpack.BackpackConfig;
import com.cdp.codpattern.config.backpack.BackpackConfigRepository;
import com.cdp.codpattern.config.path.ConfigPath;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

final class BackpackRewards {
    static final List<String> EMPTY = List.of("", "", "");
    static final int SLOT_COUNT = EMPTY.size();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().excludeFieldsWithModifiers(Modifier.TRANSIENT).create();

    private BackpackRewards() {}

    static List<String> slots(BackpackConfig.Backpack backpack) {
        List<String> saved = storedSlots(backpack);
        List<String> usable = new ArrayList<>(EMPTY);
        var tiers = new HashSet<Integer>();
        for (int i = 0; i < SLOT_COUNT; i++) {
            var reward = StreakRewards.byId(saved.get(i)).orElse(null);
            if (reward != null && reward.enabled() && tiers.add(reward.threshold().getAsInt())) usable.set(i, saved.get(i));
        }
        return List.copyOf(usable);
    }

    private static List<String> storedSlots(BackpackConfig.Backpack backpack) {
        if (backpack == null) return EMPTY;
        List<String> saved = ((BackpackRewardData) backpack).killstreak$getSlots();
        if (saved == null || saved.isEmpty()) return EMPTY;
        List<String> stored = new ArrayList<>(EMPTY);
        for (int i = 0; i < Math.min(SLOT_COUNT, saved.size()); i++) {
            String id = saved.get(i);
            if (id != null) stored.set(i, id);
        }
        return stored;
    }

    static BackpackConfig.Backpack selected(ServerPlayer player) {
        try {
            var data = BackpackConfigRepository.getConfig().getPlayerData().get(player.getStringUUID());
            return data == null ? null : data.getBackpacks_MAP().get(data.getSelectedBackpack());
        } catch (IllegalStateException failure) {
            return null;
        }
    }

    static void open(ServerPlayer player, int id) { update(player, id, null); }

    static void save(ServerPlayer player, StreakNetwork.BackpackSet request) { update(player, request.backpack(), request); }

    private static void update(ServerPlayer player, int id, StreakNetwork.BackpackSet request) {
        BackpackConfig.Backpack backpack = null;
        String status = "";
        try {
            Path path = ConfigPath.SERVERBACKPACK.getPath(player.server).toAbsolutePath();
            var config = BackpackConfigRepository.getConfig();
            var data = config.getPlayerData().get(player.getStringUUID());
            if (data == null) data = BackpackConfigRepository.loadOrCreatePlayer(player.getStringUUID(), ConfigPath.SERVERBACKPACK.getPath(player.server));
            backpack = data.getBackpacks_MAP().get(id);
            if (backpack == null) status = "missing";
            else if (request != null) status = save(backpack, request, path);
        } catch (IOException | RuntimeException failure) {
            LogUtils.getLogger().warn("Unable to update backpack killstreak rewards for {}", player.getStringUUID(), failure);
            status = "failed";
        }
        StreakNetwork.sendBackpack(player, new StreakNetwork.BackpackView(id, backpack != null, storedSlots(backpack), StreakRewards.choices(), status));
    }

    private static String save(BackpackConfig.Backpack backpack, StreakNetwork.BackpackSet request, Path path) throws IOException {
        List<String> current = storedSlots(backpack);
        int slot = request.slot();
        if (slot < 0 || slot >= SLOT_COUNT) return "invalid";
        if (!current.get(slot).equals(request.expected())) return "stale";
        if (!request.reward().isEmpty()) {
            var selected = StreakRewards.byId(request.reward()).orElse(null);
            if (selected == null) return "invalid";
            if (!selected.enabled()) return "disabled";
            for (int i = 0; i < SLOT_COUNT; i++) {
                if (i == slot) continue;
                var other = StreakRewards.byId(current.get(i)).orElse(null);
                if (other != null && other.enabled() && other.threshold().getAsInt() == selected.threshold().getAsInt()) return "tier_used";
            }
        }
        var updated = new ArrayList<>(current);
        updated.set(slot, request.reward());
        var persistent = (BackpackRewardData) backpack;
        List<String> previous = persistent.killstreak$getSlots();
        persistent.killstreak$setSlots(updated.equals(EMPTY) ? null : List.copyOf(updated));
        try {
            persist(path, BackpackConfigRepository.getConfig());
        } catch (IOException | RuntimeException failure) {
            persistent.killstreak$setSlots(previous);
            throw failure;
        }
        return "saved";
    }

    private static void persist(Path path, BackpackConfig config) throws IOException {
        // Older codPattern releases swallow write failures. Keep the repository's JSON format and replace it only after writing succeeds.
        Path temporary = Files.createTempFile(path.getParent(), "backpack-killstreak-", ".tmp");
        try {
            Files.writeString(temporary, GSON.toJson(config));
            try {
                Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unavailable) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
