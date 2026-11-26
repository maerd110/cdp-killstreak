package com.cdp.killstreak;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkHooks;

public final class UavAircraft extends Mob {
    private static final EntityDataAccessor<Boolean> COUNTER = SynchedEntityData.defineId(UavAircraft.class, EntityDataSerializers.BOOLEAN);

    UavAircraft(EntityType<? extends UavAircraft> type, Level level) {
        super(type, level);
        setNoAi(true);
        setNoGravity(true);
    }

    static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes().add(Attributes.MAX_HEALTH, 30).add(Attributes.MOVEMENT_SPEED, 0);
    }

    @Override protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(COUNTER, false);
    }

    void setCounter(boolean counter) { entityData.set(COUNTER, counter); }
    boolean isCounter() { return entityData.get(COUNTER); }

    void setDurability(float health) {
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(health);
        setHealth(health);
    }

    void follow(Vec3 next) {
        Vec3 motion = next.subtract(position());
        if (motion.horizontalDistanceSqr() > 1.0e-6) {
            float yaw = (float) Math.toDegrees(Math.atan2(-motion.x, motion.z));
            setYRot(yaw);
            setYHeadRot(yaw);
            setYBodyRot(yaw);
        }
        setPos(next.x, next.y, next.z);
        setDeltaMovement(Vec3.ZERO);
    }

    @Override public void travel(Vec3 movement) { }
    @Override public boolean isPushable() { return false; }
    @Override public boolean removeWhenFarAway(double distance) { return false; }
    @Override public void kill() { discard(); }
    @Override protected boolean shouldDropLoot() { return false; }

    @Override public boolean hurt(DamageSource source, float amount) {
        return !level().isClientSide && UavService.canDamage(this, source) && super.hurt(source, amount);
    }

    @Override public Packet<ClientGamePacketListener> getAddEntityPacket() { return NetworkHooks.getEntitySpawningPacket(this); }
}
