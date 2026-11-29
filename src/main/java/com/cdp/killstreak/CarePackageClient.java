package com.cdp.killstreak;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import org.lwjgl.glfw.GLFW;

final class CarePackageClient {
    private static int nearby = -1, holding = -1, progressTarget = -1, elapsed, nextPulse;
    private static int required = 1;
    private static long syncedAt;

    private CarePackageClient() {}

    static boolean inReach() { return nearby >= 0; }

    static void tick(Minecraft client) {
        var player = client.player;
        if (player == null || client.level == null) {
            clear();
            return;
        }
        nearby = -1;
        if (client.screen == null && client.isWindowActive() && player.isAlive() && !player.isSpectator()
                && !RewardCallInClient.active() && !StreakClient.hasRemoteView()) {
            double closest = CarePackageService.CLAIM_RANGE * CarePackageService.CLAIM_RANGE;
            for (var crate : client.level.getEntitiesOfClass(CarePackageEntity.class,
                    player.getBoundingBox().inflate(CarePackageService.CLAIM_RANGE), candidate -> candidate.claimable()
                            && (!candidate.survivorsOnly() || StreakClient.canClaimInfectionDrop()))) {
                var grip = crate.position().add(0, .85, 0);
                double distance = player.distanceToSqr(grip);
                if (distance >= closest || client.level.clip(new ClipContext(player.getEyePosition(), grip,
                        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).getType() != HitResult.Type.MISS) continue;
                closest = distance;
                nearby = crate.getId();
            }
        }
        var binding = ClientRewardInput.CARE_CLAIM;
        var key = binding.getKey();
        long window = client.getWindow().getWindow();
        boolean pressed = nearby >= 0 && !StreakClient.hasBonus() && binding.isActiveAndMatches(key)
                && (key.getType() == InputConstants.Type.MOUSE ? GLFW.glfwGetMouseButton(window, key.getValue()) == GLFW.GLFW_PRESS
                : key.getType() == InputConstants.Type.KEYSYM ? InputConstants.isKeyDown(window, key.getValue()) : binding.isDown());
        int target = pressed ? nearby : -1;
        if (target != holding || target >= 0 && player.tickCount >= nextPulse) {
            if (target != holding) elapsed = 0;
            holding = target;
            nextPulse = player.tickCount + 4;
            StreakNetwork.careClaim(target);
        }
    }

    static void progress(int entity, int ticks, int total) {
        progressTarget = entity;
        required = Math.max(1, total);
        elapsed = Mth.clamp(ticks, 0, required);
        syncedAt = Util.getMillis();
    }

    static int drawDropCountdown(GuiGraphics graphics, int width, int radarBottom, int seconds) {
        if (seconds <= 0) return radarBottom;
        var font = Minecraft.getInstance().font;
        var label = Component.translatable("hud.cdp_killstreak.infection_airdrop_countdown", seconds);
        int right = width - 8;
        int left = right - font.width(label) - 10;
        int top = Math.max(8, radarBottom + 4);
        graphics.fill(left, top, right, top + 15, 0xB2243034);
        graphics.drawString(font, label, left + 5, top + 4, 0xFFF1E8CE, true);
        return top + 15;
    }

    static void draw(GuiGraphics graphics, int width, int height) {
        var font = Minecraft.getInstance().font;
        int center = width / 2, top = height - 63;
        if (RewardCallInClient.markerReady()) {
            var prompt = Component.translatable("hud.cdp_killstreak.care_throw",
                    ClientRewardInput.PRIMARY.getTranslatedKeyMessage(), ClientRewardInput.CARE_CANCEL.getTranslatedKeyMessage());
            graphics.drawCenteredString(font, prompt, center, top, 0xFFE6EBDC);
            return;
        }
        if (nearby < 0) return;
        boolean full = StreakClient.hasBonus();
        var prompt = full ? Component.translatable("message.cdp_killstreak.care_slot_full")
                : Component.translatable("hud.cdp_killstreak.care_hold", ClientRewardInput.CARE_CLAIM.getTranslatedKeyMessage());
        int half = Math.max(40, font.width(prompt) / 2 + 6);
        graphics.fill(center - half, top - 4, center + half, top + 15, 0xB2243034);
        graphics.drawCenteredString(font, prompt, center, top, 0xFFF1E8CE);
        if (full) return;
        float progress = progressTarget == nearby && holding == nearby && elapsed > 0
                ? Math.min(required, elapsed + Mth.clamp((Util.getMillis() - syncedAt) / 50f, 0, 3)) : 0;
        graphics.fill(center - half + 3, top + 10, center + half - 3, top + 12, 0xFF4B5756);
        graphics.fill(center - half + 3, top + 10, center - half + 3
                + Math.round((2 * half - 6) * progress / required), top + 12, 0xFFF3CB74);
    }

    static void clear() {
        nearby = holding = progressTarget = -1;
        elapsed = nextPulse = 0;
    }
}
