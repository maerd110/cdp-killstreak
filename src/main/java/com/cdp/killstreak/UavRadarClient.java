package com.cdp.killstreak;

import com.cdp.codpattern.client.gui.minimap.MinimapClient;
import com.cdp.codpattern.client.gui.minimap.MinimapData;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

final class UavRadarClient {
    private static final ResourceLocation SOURCE = KillstreakMod.id("uav_radar");
    private static final MinimapData.Style OBJECTIVE_A = new MinimapData.Style(0xFF96E3DC, 1f, 0, false, false);
    private static final MinimapData.Style OBJECTIVE_B = new MinimapData.Style(0xFFDDC2FC, 1f, 0, false, false);
    private static final MinimapData.Style ALLY = new MinimapData.Style(0xFF70C8D7, .75f, 1, true, false);
    private static final MinimapData.Style ENEMY = new MinimapData.Style(0xFFFF6264, 1f, 2, false, true);
    private static final MinimapData.Style TRACKED = new MinimapData.Style(0xFFFF6969, 1f, 3, false, false);
    private static MinimapClient.Session session;
    private static UavRadarPacket view = UavRadarPacket.CLEAR;

    private UavRadarClient() {}

    static void register() {
        MinimapClient.registerSuppression(SOURCE, DroneCamera::active);
    }

    static void receive(UavRadarPacket update) {
        if (update.dimension() == null) {
            if (session != null) MinimapClient.clearLayer(SOURCE, session);
            session = null;
            view = UavRadarPacket.CLEAR;
            RewardNotices.clear();
            return;
        }
        var current = MinimapClient.currentSession().orElse(null);
        var level = Minecraft.getInstance().level;
        if (level == null || current == null || !update.dimension().equals(current.dimension())
                || !update.dimension().equals(level.dimension().location())) return;
        view = update;
        session = current;
        MinimapClient.submit(SOURCE, current, toLayer(update, level.getGameTime()));
    }

    private static MinimapData.Layer toLayer(UavRadarPacket update, long receivedTick) {
        if (update.jammed()) return new MinimapData.Layer(true, List.of(), null);
        var markers = new ArrayList<MinimapData.Marker>();
        for (int i = 0; i < update.objectives().size(); i++) {
            markers.add(marker(MinimapData.OBJECTIVE, update.objectives().get(i),
                    Component.literal(i == 0 ? "A" : "B"), i == 0 ? OBJECTIVE_A : OBJECTIVE_B));
        }
        for (var ally : update.allies()) markers.add(marker(MinimapData.ALLY, ally, Component.empty(), ALLY));
        for (var enemy : update.enemies()) markers.add(marker(MinimapData.ENEMY, enemy, Component.empty(), ENEMY));
        if (update.tracked() != null) {
            markers.add(marker(MinimapData.TRACKED, update.tracked(), Component.empty(), TRACKED));
        }
        var scan = update.interval() > 0
                ? new MinimapData.Scan(receivedTick, update.remaining(), update.scanAge(), update.interval()) : null;
        return new MinimapData.Layer(false, markers, scan);
    }

    private static MinimapData.Marker marker(ResourceLocation type, UavRadarPacket.Point point,
                                            Component label, MinimapData.Style style) {
        return new MinimapData.Marker(type, point.x(), point.z(), style.rotatesWithWorld() ? point.yaw() : 0, label, style);
    }

    static boolean insideMap(Vec3 position) {
        if (session == null || view.jammed() || !session.equals(MinimapClient.currentSession().orElse(null))) return true;
        return position.x >= view.minX() - .25 && position.x <= view.minX() + view.width() + .25
                && position.z >= view.minZ() - .25 && position.z <= view.minZ() + view.depth() + .25;
    }
}
