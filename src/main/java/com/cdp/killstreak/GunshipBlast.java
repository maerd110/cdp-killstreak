package com.cdp.killstreak;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;

@Mod.EventBusSubscriber(modid = KillstreakMod.ID, value = Dist.CLIENT)
public final class GunshipBlast {
    private static final ResourceLocation FLASH = KillstreakMod.id("textures/gui/cannon_flash.png");
    private static final ResourceLocation SMOKE = KillstreakMod.id("textures/gui/cannon_smoke.png");
    private static final int TEXTURE_SIZE = 96;
    private static final Deque<Impact> IMPACTS = new ArrayDeque<>();
    private static final List<Sprite> SPRITES = new ArrayList<>();
    private static ClientLevel activeLevel;

    private GunshipBlast() {}

    private record Impact(Vec3 position, float scale, float opticDiameter, long started, boolean explosive) {
        float lifetime() { return explosive ? 1.8f : .58f; }
    }

    private record Sprite(ResourceLocation texture, float x, float y, float width, float height,
                          float distance, float opticDiameter, float light, float alpha) {}

    static void add(ClientLevel level, Vec3 at, int cannon, boolean explosive) {
        switchLevel(level);
        if (IMPACTS.size() >= 64) IMPACTS.removeFirst();
        float scale = switch (cannon) { case 2 -> 6.4f; case 1 -> 4.5f; default -> explosive ? 3.3f : 2.1f; };
        float opticDiameter = switch (cannon) { case 2 -> .084f; case 1 -> .062f; default -> explosive ? .052f : .033f; };
        IMPACTS.addLast(new Impact(at, scale, opticDiameter, Util.getMillis(), explosive));
    }

    private static void switchLevel(ClientLevel level) {
        if (activeLevel != level) {
            IMPACTS.clear();
            SPRITES.clear();
        }
        activeLevel = level;
    }

    @SubscribeEvent
    public static void project(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        var client = Minecraft.getInstance();
        switchLevel(client.level);
        SPRITES.clear();
        if (client.level == null || client.player == null || IMPACTS.isEmpty()) return;

        long now = Util.getMillis();
        IMPACTS.removeIf(impact -> now - impact.started() >= 1000 * impact.lifetime());
        Vec3 camera = event.getCamera().getPosition();
        Matrix4f projection = event.getProjectionMatrix();
        var transform = new Matrix4f(projection).mul(event.getPoseStack().last().pose());
        for (var impact : IMPACTS) {
            Vec3 at = impact.position();
            if (at.distanceToSqr(camera) > 960 * 960) continue;
            float scale = impact.scale();
            Vec3 centre = at.add(0, .42 + scale * .28, 0);
            var delta = centre.subtract(camera);
            var point = new Vector4f((float) delta.x, (float) delta.y, (float) delta.z, 1).mul(transform);
            if (point.w < .10f || Math.abs(point.x) > point.w * 1.25 || Math.abs(point.y) > point.w * 1.25) continue;

            // Check terrain here because the optic composites the blast after the world particle pass.
            var obstruction = client.level.clip(new ClipContext(camera, centre, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, client.player));
            if (obstruction.getType() != HitResult.Type.MISS) continue;
            float age = (now - impact.started()) / 1000f;
            float smoke = Mth.clamp(age / .18f, 0, 1) * (1 - age / impact.lifetime());
            int puffs = impact.explosive() ? 4 : 2;
            for (int i = 0; i < puffs; i++) {
                float angle = i * 2.4f;
                float spread = scale * (.22f + age * .36f);
                Vec3 cloud = delta.add(Mth.cos(angle) * spread, scale * (age * .45 + i * .075),
                        Mth.sin(angle) * spread);
                var cloudPoint = new Vector4f((float) cloud.x, (float) cloud.y, (float) cloud.z, 1).mul(transform);
                addSprite(projection, cloudPoint, SMOKE, scale * (.85f + age * .9f),
                        impact.opticDiameter() * (.80f + age * .44f), .67f, smoke);
            }
            float progress = age / (impact.explosive() ? .57f : .30f);
            if (progress >= 1) continue;
            float expansion = .85f + progress * .65f;
            float heat = 1 - progress * .48f;
            addSprite(projection, point, FLASH, scale * expansion, impact.opticDiameter() * expansion, heat,
                    (1 - progress) * (1 - progress * .46f));
        }
        SPRITES.sort(Comparator.comparingDouble(Sprite::distance).reversed());
    }

    private static void addSprite(Matrix4f projection, Vector4f point, ResourceLocation texture,
                                  float size, float opticDiameter, float light, float alpha) {
        if (point.w < .10f || alpha <= 0) return;
        float scale = size / (2 * point.w);
        SPRITES.add(new Sprite(texture, (1 + point.x / point.w) * .5f, (1 - point.y / point.w) * .5f,
                projection.m00() * scale, projection.m11() * scale, point.w, opticDiameter, light, alpha));
    }

    static void draw(GuiGraphics graphics, int width, int height) {
        if (SPRITES.isEmpty()) return;
        boolean optics = DroneCamera.active() && StreakClient.remotePhase() == RemotePhase.GUNSHIP;
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        for (var sprite : SPRITES) {
            float minimum = optics ? height * sprite.opticDiameter() : 0;
            int w = Mth.clamp(Math.round(Math.max(sprite.width() * width, minimum)), 2, width * 2);
            int h = Mth.clamp(Math.round(Math.max(sprite.height() * height, minimum)), 2, height * 2);
            int x = Math.round(sprite.x() * width - w * .5f), y = Math.round(sprite.y() * height - h * .5f);
            graphics.setColor(sprite.light(), sprite.light(), sprite.light(), sprite.alpha());
            graphics.blit(sprite.texture(), x, y, w, h, 0, 0, TEXTURE_SIZE, TEXTURE_SIZE, TEXTURE_SIZE, TEXTURE_SIZE);
        }
        graphics.setColor(1, 1, 1, 1);
        RenderSystem.disableBlend();
        SPRITES.clear();
    }
}

