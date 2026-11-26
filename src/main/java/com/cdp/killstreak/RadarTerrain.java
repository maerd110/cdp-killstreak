package com.cdp.killstreak;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;

final class RadarTerrain {
    private static final int SIZE = 128;
    private static final int ROWS_PER_TICK = 8;
    private static final int UNKNOWN = 0xFF202224;
    private static final ResourceLocation TEXTURE = KillstreakMod.id("radar/terrain");
    private final BlockPos.MutableBlockPos column = new BlockPos.MutableBlockPos();
    private DynamicTexture texture;
    private ClientLevel level;
    private float x, z, width, depth;
    private int floorY;
    private int row;
    private long tick = Long.MIN_VALUE, refreshAt;

    void tick(ClientLevel current, UavRadarPacket view) {
        long now = current.getGameTime();
        if (level != current || x != view.minX() || z != view.minZ()
                || width != view.width() || depth != view.depth() || floorY != view.floorY()) {
            close();
            level = current;
            x = view.minX();
            z = view.minZ();
            width = view.width();
            depth = view.depth();
            floorY = view.floorY();
            texture = new DynamicTexture(SIZE, SIZE, false);
            texture.setFilter(true, false);
            texture.getPixels().fillRect(0, 0, SIZE, SIZE, UNKNOWN);
            Minecraft.getInstance().getTextureManager().register(TEXTURE, texture);
        }
        if (tick == now) return;
        tick = now;
        if (row == SIZE) {
            if (now < refreshAt) return;
            row = 0;
        }
        NativeImage pixels = texture.getPixels();
        int end = Math.min(SIZE, row + ROWS_PER_TICK);
        for (; row < end; row++) {
            int blockZ = Mth.floor(z + (row + .5f) * depth / SIZE);
            for (int col = 0; col < SIZE; col++) {
                int blockX = Mth.floor(x + (col + .5f) * width / SIZE);
                pixels.setPixelRGBA(col, row, sample(blockX, blockZ, pixels.getPixelRGBA(col, row)));
            }
        }
        texture.upload();
        if (row == SIZE) refreshAt = now + 45;
    }

    private int sample(int bx, int bz, int cached) {
        if (!level.hasChunk(bx >> 4, bz >> 4)) return cached;
        int height = height(bx, bz);
        column.set(bx, height - 1, bz);
        var state = level.getBlockState(column);
        int rgb = state.getMapColor(level, column).col;
        if (state.isAir()) return UNKNOWN;
        int luminance = rgb == 0 ? 114 : ((rgb >> 16 & 255) * 3 + (rgb >> 8 & 255) * 6 + (rgb & 255)) / 10;
        int north = (bz & 15) == 0 && !level.hasChunk(bx >> 4, (bz - 1) >> 4) ? height : height(bx, bz - 1);
        int west = (bx & 15) == 0 && !level.hasChunk((bx - 1) >> 4, bz >> 4) ? height : height(bx - 1, bz);
        int relief = Mth.clamp((height - north) * 13 + (height - west) * 9, -44, 52);
        int elevation = Mth.clamp((height - floorY - 2) * 4, -12, 54);
        int shade = Mth.clamp(35 + luminance * 3 / 8 + elevation + relief, 24, 190);
        return 0xFF000000 | (shade + 4) << 16 | (shade + 2) << 8 | shade;
    }

    private int height(int bx, int bz) { return level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz); }

    void draw(GuiGraphics graphics, int x, int y, int width, int height) {
        if (texture != null) graphics.blit(TEXTURE, x, y, width, height, 0, 0, SIZE, SIZE, SIZE, SIZE);
    }

    void close() {
        if (texture != null) Minecraft.getInstance().getTextureManager().release(TEXTURE);
        texture = null;
        level = null;
        row = 0;
        tick = Long.MIN_VALUE;
        refreshAt = 0;
    }
}
