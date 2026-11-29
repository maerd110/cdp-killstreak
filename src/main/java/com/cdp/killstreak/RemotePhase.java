package com.cdp.killstreak;

import net.minecraft.network.FriendlyByteBuf;

enum RemotePhase {
    NONE, DRONE, ARMED, DIVING, BOOSTED, ATTACK_DRONE, GUIDE, GUNSHIP, ROVER, ROVER_AUTO, MARKER;

    boolean drone() { return this == DRONE || this == ATTACK_DRONE; }
    boolean groundControl() { return this == ROVER; }
    boolean burstWeapon() { return this == ATTACK_DRONE || groundControl(); }
    boolean missile() { return this == ARMED || movingMissile(); }
    boolean movingMissile() { return this == DIVING || this == BOOSTED; }
    boolean trackingTargets() { return missile() || this == GUNSHIP; }

    static RemotePhase read(FriendlyByteBuf buffer) {
        int ordinal = buffer.readUnsignedByte();
        var values = values();
        if (ordinal >= values.length) throw new IllegalArgumentException("Unknown remote reward phase");
        return values[ordinal];
    }

    void write(FriendlyByteBuf buffer) { buffer.writeByte(ordinal()); }
}
