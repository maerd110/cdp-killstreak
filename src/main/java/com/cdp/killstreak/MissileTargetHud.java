package com.cdp.killstreak;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Mod.EventBusSubscriber(modid = KillstreakMod.ID, value = Dist.CLIENT)
public final class MissileTargetHud {
    private static final int RED = 0xFFFF454D;
    private static Map<Integer, StreakNetwork.Target> previous = Map.of();
    private static Map<Integer, StreakNetwork.Target> targets = Map.of();
    private static List<Box> projected = List.of();

    private record Box(float left, float top, float right, float bottom, boolean covered) {}

    private MissileTargetHud() {}

    static void receive(StreakNetwork.MissileTargets update) {
        if (update.entityId() != StreakClient.remoteEntityId() || !StreakClient.remotePhase().trackingTargets()) return;
        previous = targets;
        targets = new HashMap<>();
        for (var target : update.targets()) targets.put(target.id(), target);
    }

    static void clear() {
        previous = targets = Map.of();
        projected = List.of();
    }

    @SubscribeEvent
    public static void project(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || !DroneCamera.active()
                || !StreakClient.remotePhase().trackingTargets() || DroneCamera.gunshipIntro() < 1) return;
        var camera = event.getCamera().getPosition();
        var transform = new Matrix4f(event.getProjectionMatrix()).mul(event.getPoseStack().last().pose());
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        float partial = event.getPartialTick();
        projected = targets.values().stream().map(target -> {
            var older = previous.getOrDefault(target.id(), target);
            Vec3 feet = older.feet().lerp(target.feet(), partial);
            if (level.getEntity(target.id()) instanceof Player player && player.isAlive() && !player.isSpectator()) {
                Vec3 rendered = player.getPosition(partial);
                if (rendered.distanceToSqr(feet) < 4) feet = rendered;
            }
            return projectBox(transform, feet.subtract(camera), target);
        }).filter(java.util.Objects::nonNull).toList();
    }

    private static Box projectBox(Matrix4f view, Vec3 feet, StreakNetwork.Target target) {
        float left = Float.POSITIVE_INFINITY, top = Float.POSITIVE_INFINITY;
        float right = Float.NEGATIVE_INFINITY, bottom = Float.NEGATIVE_INFINITY;
        float r = target.width() * .50f;
        for (int corner = 0; corner < 8; corner++) {
            var v = new Vector4f((float) feet.x + ((corner & 1) == 0 ? -r : r),
                    (float) feet.y + ((corner & 2) == 0 ? 0 : target.height()),
                    (float) feet.z + ((corner & 4) == 0 ? -r : r), 1).mul(view);
            if (v.w <= .05f) return null;
            float x = (1 + v.x / v.w) * .5f;
            float y = (1 - v.y / v.w) * .5f;
            left = Math.min(left, x);
            right = Math.max(right, x);
            top = Math.min(top, y);
            bottom = Math.max(bottom, y);
        }
        return right < 0 || left > 1 || bottom < 0 || top > 1 ? null : new Box(left, top, right, bottom, target.covered());
    }

    static void draw(GuiGraphics gui, int width, int height) {
        for (Box box : projected) {
            int cx = Mth.floor((box.left + box.right) * width / 2);
            int cy = Mth.floor((box.top + box.bottom) * height / 2);
            int left = Mth.clamp(Math.min(Mth.floor(box.left * width) - 1, cx - 5), 0, width - 1);
            int right = Mth.clamp(Math.max(Mth.ceil(box.right * width) + 1, cx + 5), 0, width - 1);
            int top = Mth.clamp(Math.min(Mth.floor(box.top * height) - 1, cy - 5), 0, height - 1);
            int bottom = Mth.clamp(Math.max(Mth.ceil(box.bottom * height) + 1, cy + 5), 0, height - 1);
            if (!box.covered) {
                gui.renderOutline(left, top, right - left + 1, bottom - top + 1, RED);
                continue;
            }
            for (int x = left; x <= right; x += 6) {
                int end = Math.min(x + 3, right + 1);
                gui.fill(x, top, end, top + 1, RED);
                gui.fill(x, bottom, end, bottom + 1, RED);
            }
            for (int y = top; y <= bottom; y += 6) {
                int end = Math.min(y + 3, bottom + 1);
                gui.fill(left, y, left + 1, end, RED);
                gui.fill(right, y, right + 1, end, RED);
            }
        }
        projected = List.of();
    }
}
