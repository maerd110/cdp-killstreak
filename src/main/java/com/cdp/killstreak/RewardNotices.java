package com.cdp.killstreak;

import com.cdp.codpattern.client.gui.minimap.MinimapClient;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

import java.util.ArrayDeque;
import java.util.Deque;

final class RewardNotices {
    private static final int CARD = 27;
    private static final int STEP = CARD + 4;
    private static final int LIFE = 3100;
    private static final int FADE = 620;
    private static final int SHIFT = 220;
    private static final Deque<Notice> QUEUE = new ArrayDeque<>();
    private static long arrival;

    private record Notice(ResourceLocation reward, String user, boolean ally, long time) {}

    private RewardNotices() {}

    static void receive(ResourceLocation reward, String user, boolean ally) {
        if (QUEUE.size() == 3) QUEUE.removeLast();
        arrival = Util.getMillis();
        QUEUE.addFirst(new Notice(reward, user, ally, arrival));
    }

    static void clear() { QUEUE.clear(); }

    static void draw(GuiGraphics gui, int width, int height) {
        long now = Util.getMillis();
        QUEUE.removeIf(notice -> now - notice.time() >= LIFE);
        if (QUEUE.isEmpty()) return;
        int x = 6, y = Math.round(height * .322f);
        var minimap = MinimapClient.visibleBounds(height);
        if (minimap.isPresent()) y = Math.max(y, minimap.get().bottom() + 4 + STEP);
        int cardWidth = Math.min(134, width / 3);
        if (cardWidth < 56) return;
        float t = Mth.clamp((now - arrival) / (float) SHIFT, 0, 1);
        int slide = Math.round(STEP * (1 - t) * (1 - t));
        gui.enableScissor(x, Math.max(0, y - STEP), x + cardWidth, y + CARD);
        int i = 0;
        for (var notice : QUEUE) {
            int top = y - i++ * STEP + slide;
            float alpha = Math.min(1, (LIFE - (now - notice.time())) / (float) FADE);
            if (alpha > .02f) drawCard(gui, notice, x, top, cardWidth, alpha);
        }
        gui.disableScissor();
    }

    private static void drawCard(GuiGraphics gui, Notice notice, int x, int y, int width, float alpha) {
        var font = Minecraft.getInstance().font;
        int right = x + width;
        int accent = notice.ally() ? 0x56CCF4 : 0xFF6A68;
        int surface = notice.ally() ? 0x144457 : 0x541E26;
        gui.fillGradient(x, y, right, y + CARD, color(surface, 230, alpha), color(surface, 184, alpha));
        gui.fill(x, y + CARD - 2, right - 7, y + CARD, color(accent, 255, alpha));
        gui.fill(x, y, x + 29, y + CARD - 2, color(accent, 40, alpha));
        gui.fill(x + 28, y + 3, x + 29, y + CARD - 5, color(accent, 90, alpha));
        RenderSystem.enableBlend();
        gui.setColor(1, 1, 1, alpha);
        gui.blit(StreakClient.rewardIcon(notice.reward()), x + 2, y, 25, 25, 0, 0,
                StreakClient.ICON_SIZE, StreakClient.ICON_SIZE, StreakClient.ICON_SIZE, StreakClient.ICON_SIZE);
        gui.setColor(1, 1, 1, 1);
        RenderSystem.disableBlend();
        int textX = x + 34, space = right - textX - 4;
        gui.drawString(font, font.plainSubstrByWidth(notice.user(), space), textX, y + 3, color(accent, 255, alpha), false);
        var name = Component.translatable("reward.cdp_killstreak." + notice.reward().getPath()).getString();
        gui.drawString(font, font.plainSubstrByWidth(name, space), textX, y + 14, color(0xF2F5F4, 255, alpha), false);
    }

    private static int color(int rgb, int opacity, float alpha) { return Math.round(opacity * alpha) << 24 | rgb; }
}
