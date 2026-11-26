package com.cdp.killstreak;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

record UavRadarPacket(ResourceLocation dimension, boolean jammed, float minX, float minZ, float width, float depth, int floorY, int remaining,
                      int scanAge, int interval, List<Point> allies, List<Point> enemies, List<Point> objectives, Point tracked) {
    static final int POINT_LIMIT = 96;
    static final UavRadarPacket CLEAR = inactive(null, false);

    static UavRadarPacket jammed(ResourceLocation dimension) { return inactive(dimension, true); }

    private static UavRadarPacket inactive(ResourceLocation dimension, boolean jammed) {
        return new UavRadarPacket(dimension, jammed, 0, 0, 0, 0, 0, 0, 0, 0, List.of(), List.of(), List.of(), null);
    }

    record Point(float x, float z, float yaw) {
        Point(float x, float z) { this(x, z, 0); }
    }

    void write(FriendlyByteBuf buffer) {
        buffer.writeBoolean(dimension != null);
        if (dimension == null) return;
        buffer.writeResourceLocation(dimension);
        buffer.writeBoolean(jammed);
        if (jammed) return;
        buffer.writeFloat(minX).writeFloat(minZ).writeFloat(width).writeFloat(depth);
        buffer.writeInt(floorY);
        buffer.writeVarInt(remaining).writeVarInt(scanAge).writeVarInt(interval);
        writePoints(buffer, allies);
        writePoints(buffer, enemies);
        writePoints(buffer, objectives);
        buffer.writeBoolean(tracked != null);
        if (tracked != null) buffer.writeFloat(tracked.x()).writeFloat(tracked.z());
    }

    static UavRadarPacket read(FriendlyByteBuf buffer) {
        if (!buffer.readBoolean()) return CLEAR;
        var dimension = buffer.readResourceLocation();
        if (buffer.readBoolean()) return jammed(dimension);
        return new UavRadarPacket(dimension, false, buffer.readFloat(), buffer.readFloat(), buffer.readFloat(),
                buffer.readFloat(), buffer.readInt(), buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt(),
                readPoints(buffer, POINT_LIMIT), readPoints(buffer, POINT_LIMIT), readPoints(buffer, 2),
                buffer.readBoolean() ? new Point(buffer.readFloat(), buffer.readFloat()) : null);
    }

    private static void writePoints(FriendlyByteBuf buffer, List<Point> points) {
        buffer.writeByte(points.size());
        for (var point : points) buffer.writeFloat(point.x()).writeFloat(point.z()).writeFloat(point.yaw());
    }

    private static List<Point> readPoints(FriendlyByteBuf buffer, int limit) {
        int count = buffer.readUnsignedByte();
        if (count > limit) throw new IllegalArgumentException("Too many UAV radar points");
        var points = new ArrayList<Point>(count);
        for (int i = 0; i < count; i++) points.add(new Point(buffer.readFloat(), buffer.readFloat(), buffer.readFloat()));
        return List.copyOf(points);
    }
}
