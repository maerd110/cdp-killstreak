package com.cdp.killstreak;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkHooks;

public final class AirToGroundMissile extends Mob {
    private static final EntityDataAccessor<Byte> STAGE = SynchedEntityData.defineId(AirToGroundMissile.class, EntityDataSerializers.BYTE);
    AirToGroundMissile(EntityType<? extends AirToGroundMissile> type, Level level) {
        super(type, level);
        setNoAi(true);
        setNoGravity(true);
    }

    static AttributeSupplier.Builder attributes() { return Mob.createMobAttributes().add(Attributes.MOVEMENT_SPEED, 0); }

    @Override protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(STAGE, (byte) 0);
    }

    int engineStage() { return entityData.get(STAGE); }
    void engineStage(boolean boost) { entityData.set(STAGE, (byte) (boost ? 2 : 1)); }

    void fly(Vec3 position, StreakNetwork.PilotInput input) {
        setYRot(input.yaw());
        setYHeadRot(input.yaw());
        setYBodyRot(input.yaw());
        setXRot(MissileMotion.pitch(input.pitch()));
        setPos(position.x, position.y, position.z);
        setDeltaMovement(Vec3.ZERO);
    }

    @Override public void travel(Vec3 movement) { }
    @Override public boolean isPushable() { return false; }
    @Override public boolean removeWhenFarAway(double distance) { return false; }
    @Override public void kill() { discard(); }
    @Override public boolean hurt(DamageSource source, float amount) { return false; }
    @Override public Packet<ClientGamePacketListener> getAddEntityPacket() { return NetworkHooks.getEntitySpawningPacket(this); }
}
