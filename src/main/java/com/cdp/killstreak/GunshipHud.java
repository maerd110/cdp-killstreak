package com.cdp.killstreak;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

final class GunshipHud {
    private static final net.minecraft.resources.ResourceLocation FLYBY_MIST = KillstreakMod.id("textures/gui/flyby_mist.png");
    private static final String[] CANNONS = {"25 mm", "40 mm", "105 mm"};

    private GunshipHud() {}

    static void draw(GuiGraphics g, int width, int height, float partialTick) {
        float progress = DroneCamera.gunshipIntro();
        if (progress < DroneCamera.GUNSHIP_EXTERIOR_END) {
            drawExterior(g, width, height, progress / DroneCamera.GUNSHIP_EXTERIOR_END);
            letterbox(g, width, height);
            return;
        }
        if (progress < DroneCamera.GUNSHIP_CONSOLE_END) {
            float sequence = (progress - DroneCamera.GUNSHIP_EXTERIOR_END)
                    / (DroneCamera.GUNSHIP_CONSOLE_END - DroneCamera.GUNSHIP_EXTERIOR_END);
            if (sequence < .059f) {
                g.fill(0, 0, width, height, 0xFF000000);
                return;
            }
            GunshipConsole.draw(g, width, height, sequence);
            veil(g, width, height, 1 - DroneCamera.ease((sequence - .059f) / .13f), 0);
            letterbox(g, width, height);
            return;
        }
        AerialHud.draw(g, width, height, partialTick);
        float link = (progress - DroneCamera.GUNSHIP_CONSOLE_END) / (1 - DroneCamera.GUNSHIP_CONSOLE_END);
        if (link < 1) {
            veil(g, width, height, 1 - DroneCamera.ease(link / .85f), 0);
            int band = Math.round(height * .43f * (1 - DroneCamera.ease(link)));
            int y = height / 2;
            g.fillGradient(0, y - band, width, y, 0x0053A58E, 0xB4D5E9DE);
            g.fillGradient(0, y, width, y + band, 0xB4D5E9DE, 0x0053A58E);
            letterbox(g, width, height);
        }
    }

    private static void letterbox(GuiGraphics g, int width, int height) {
        int pictureHeight = Math.min(height, width / 2);
        int pictureWidth = pictureHeight * 2;
        int top = (height - pictureHeight) / 2;
        int left = (width - pictureWidth) / 2;
        int bottom = top + pictureHeight, right = left + pictureWidth;
        g.fill(0, 0, width, top, 0xFF000000);
        g.fill(0, bottom, width, height, 0xFF000000);
        g.fill(0, top, left, bottom, 0xFF000000);
        g.fill(right, top, width, bottom, 0xFF000000);
    }

    static void drawCrewSubtitle(GuiGraphics g, int width, int height) {
        if (!showsCrewSubtitle()) return;
        var font = Minecraft.getInstance().font;
        var line = Component.translatable("hud.cdp_killstreak.gunship.radio_speaker")
                .withStyle(style -> style.withColor(0x56CCF4))
                .append(Component.translatable("hud.cdp_killstreak.gunship.radio_line")
                        .withStyle(style -> style.withColor(0xFFFFFF)));
        int textWidth = font.width(line);
        int pictureHeight = Math.min(height, width / 2);
        float scale = Math.min(1f, (pictureHeight * 2 - 16f) / Math.max(textWidth, 1));
        if (scale <= 0) return;
        g.pose().pushPose();
        g.pose().translate(width / 2f, (height + pictureHeight) / 2f - 21f, 0);
        g.pose().scale(scale, scale, 1);
        int start = -textWidth / 2;
        g.fill(start - 5, -3, start + textWidth + 5, font.lineHeight + 2, 0xA012181B);
        g.drawString(font, line, start, 0, 0xFFFFFFFF, true);
        g.pose().popPose();
    }

    static boolean showsCrewSubtitle() {
        float progress = DroneCamera.gunshipIntro();
        return progress >= .14f && progress < .79f;
    }

    static void drawAmmunition(GuiGraphics g, int x, int y) {
        var font = Minecraft.getInstance().font;
        int selected = StreakClient.remoteWeapon();
        for (int i = 0; i < CANNONS.length; i++) {
            int left = x + i * 47, ammunition = StreakClient.cannonAmmo(i);
            int color = ammunition == 0 ? AerialHud.AMBER : i == selected ? AerialHud.LIT : AerialHud.TEXT;
            g.fill(left, y, left + 44, y + 24, i == selected ? 0xD1284734 : AerialHud.PANEL);
            g.fill(left, y + 23, left + 44, y + 24, i == selected ? color : 0x8061806A);
            g.drawCenteredString(font, CANNONS[i], left + 22, y + 3, color);
            g.drawCenteredString(font, Integer.toString(ammunition), left + 22, y + 13, color);
        }
        var controls = label("controls", ClientRewardInput.PRIMARY.getTranslatedKeyMessage(), ClientRewardInput.CANNON.getTranslatedKeyMessage());
        g.drawCenteredString(font, controls, g.guiWidth() / 2, g.guiHeight() - 17, AerialHud.TEXT);
    }

    private static void drawExterior(GuiGraphics g, int width, int height, float progress) {
        float rail = GunshipFlyby.railProgress(progress);
        float openingHaze = .62f * (1 - DroneCamera.ease(progress / .44f));
        float wingHaze = .19f * DroneCamera.ease((rail - .26f) / .14f)
                * (1 - DroneCamera.ease((rail - .57f) / .23f));
        float haze = Math.max(openingHaze, wingHaze);
        veil(g, width, height, haze, 0xD1DCD5);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        cloud(g, width, height, progress / .45f, -.26f, .46f, -.02f, 1f);
        cloud(g, width, height, (progress - .13f) / .60f, .70f, -.20f, .05f, .79f);
        cloud(g, width, height, (rail - .37f) / .41f, -.34f, .44f, -.21f, .68f);
        cloud(g, width, height, (rail - .49f) / .46f, -.33f, .55f, .34f, .90f);
        g.setColor(1, 1, 1, 1);
        RenderSystem.disableBlend();
        g.fillGradient(0, 0, width, height / 3, 0x3310191C, 0x0010191C);
        g.fillGradient(0, height * 2 / 3, width, height, 0x0010191C, 0x3310191C);
        veil(g, width, height, DroneCamera.ease((progress - .86f) / .14f), 0);
        veil(g, width, height, 1 - DroneCamera.ease(progress * StreakService.GUNSHIP_FLYBY_TICKS / 3f), 0);
    }

    private static void cloud(GuiGraphics g, int width, int height, float progress, float startX, float travel, float altitude, float opacity) {
        if (progress <= 0 || progress >= 1) return;
        float size = .64f + 2.0f * progress * progress;
        float fade = DroneCamera.ease(progress / .23f) * (1 - DroneCamera.ease((progress - .52f) / .48f));
        int w = Math.round(width * size);
        int h = Math.round(height * size * 1.36f);
        int x = Math.round(width * (.5f + startX + travel * progress) - w / 2f);
        int y = Math.round(height * (.5f + altitude - .17f * progress) - h / 2f);
        g.setColor(1, 1, 1, Mth.clamp(fade * opacity, 0, 1));
        g.blit(FLYBY_MIST, x, y, w, h, 0, 0, 384, 384, 384, 384);
    }

    private static void veil(GuiGraphics g, int width, int height, float opacity, int rgb) {
        int alpha = Math.round(255 * opacity);
        if (alpha > 0) g.fill(0, 0, width, height, alpha << 24 | rgb);
    }

    private static Component label(String key, Object... values) {
        return Component.translatable("hud.cdp_killstreak.gunship." + key, values);
    }
}
