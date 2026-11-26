package com.cdp.killstreak;

import com.mojang.logging.LogUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.io.IOException;
import java.util.List;

final class RewardConfigTool extends Item {
    static final String TEXT = "screen.cdp_killstreak.config.";

    RewardConfigTool() { super(new Properties().stacksTo(1)); }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND) return InteractionResultHolder.pass(stack);
        if (player instanceof ServerPlayer serverPlayer) {
            if (canEdit(serverPlayer)) send(serverPlayer, true, "");
            else serverPlayer.displayClientMessage(Component.translatable(TEXT + "access"), true);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override public void appendHoverText(ItemStack stack, Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable(TEXT + "tooltip").withStyle(ChatFormatting.GOLD));
    }

    private static boolean canEdit(ServerPlayer player) {
        return player.hasPermissions(2) && player.getMainHandItem().is(KillstreakMod.CONFIG_TOOL.get())
                && !RewardControlLock.locked(player);
    }

    static void save(ServerPlayer player, StreakNetwork.SaveConfig request) {
        if (!canEdit(player)) {
            send(player, false, "access");
            return;
        }
        StreakRewards.Reward reward = StreakRewards.ALL.stream().filter(entry -> entry.id().equals(request.reward()))
                .findFirst().orElse(null);
        if (reward == null || request.values().size() != reward.settings().size()) {
            send(player, false, "invalid");
            return;
        }
        int previousTier = reward.threshold().getAsInt();
        boolean wasEnabled = reward.enabled();
        List<Double> previous = reward.settings().stream().map(KillstreakConfig.Setting::value).toList();
        if (!previous.equals(request.expected()) || wasEnabled != request.expectedEnabled()) {
            send(player, false, "stale");
            return;
        }
        for (int i = 0; i < reward.settings().size(); i++) {
            if (!reward.settings().get(i).valid(request.values().get(i))) {
                send(player, false, "invalid");
                return;
            }
        }
        if (!previous.equals(request.values()) || wasEnabled != request.enabled()) {
            try {
                KillstreakConfig.save(reward.settings(), request.values(), request.enabled());
            } catch (IOException | RuntimeException failure) {
                LogUtils.getLogger().error("Unable to save killstreak rewards", failure);
                send(player, false, "failed");
                return;
            }
            if (!reward.settings().stream().map(KillstreakConfig.Setting::value).toList().equals(request.values())
                    || reward.enabled() != request.enabled()) {
                send(player, false, "stale");
                return;
            }
            StreakService.rewardConfigChanged();
            if (reward.threshold().getAsInt() != previousTier || reward.enabled() != wasEnabled) {
                var choices = StreakRewards.choices();
                for (ServerPlayer recipient : player.server.getPlayerList().getPlayers()) StreakNetwork.sendRewardTiers(recipient, choices);
            }
        }
        send(player, false, "saved");
    }

    private static void send(ServerPlayer player, boolean open, String status) {
        List<StreakNetwork.RewardSettings> rewards = canEdit(player) ? StreakRewards.ALL.stream()
                .map(reward -> new StreakNetwork.RewardSettings(reward.id(), reward.settings().stream()
                        .map(setting -> new StreakNetwork.NumericSetting(setting.key(), setting.value(),
                                setting.min(), setting.max(), setting.integer())).toList(), reward.enabled())).toList() : List.of();
        StreakNetwork.sendConfig(player, new StreakNetwork.ConfigView(open, status, rewards));
    }
}
