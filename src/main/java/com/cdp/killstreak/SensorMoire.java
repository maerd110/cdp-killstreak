package com.cdp.killstreak;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

final class SensorMoire {
    private static final ResourceLocation TEXTURE = KillstreakMod.id("textures/gui/sensor_moire.png");

    private SensorMoire() {}

    static void draw(GuiGraphics graphics, int x, int y, int width, int height, float opacity) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        graphics.setColor(1, 1, 1, opacity);
        graphics.blit(TEXTURE, x, y, width, height, 0, 0, 512, 288, 512, 288);
        graphics.setColor(1, 1, 1, 1);
        RenderSystem.disableBlend();
    }
}
