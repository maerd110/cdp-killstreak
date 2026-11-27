package com.cdp.killstreak;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.util.Mth;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkHooks;

public final class BombDrone extends Mob {
    private static final EntityDataAccessor<Float> TURRET_YAW = SynchedEntityData.defineId(BombDrone.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TURRET_PITCH = SynchedEntityData.defineId(BombDrone.class, EntityDataSerializers.FLOAT);
    private final RoverMotion.Wheels wheels = new RoverMotion.Wheels();
    private float renderedTurretYaw, lastTurretYaw;
    private float renderedTurretPitch, lastTurretPitch;
    private boolean turretInitialized;
    private Vec3 pilotVelocity = Vec3.ZERO;
    private int firedAt = -100;
    BombDrone(EntityType<? extends BombDrone> type, Level level) {
        super(type, level);
        setNoAi(true);
        setNoGravity(true);
    }

    static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes().add(Attributes.MAX_HEALTH, 8.0).add(Attributes.MOVEMENT_SPEED, 0.0);
    }

    void pilot(StreakNetwork.PilotInput input, AABB bounds, Vec3 owner, int range) {
        setYRot(rover() ? RoverMotion.steer(getYRot(), input) : input.yaw());
        setYHeadRot(getYRot());
        if (!rover()) setXRot(input.pitch());
        var step = motion(position(), pilotVelocity, getYRot(), input, bounds, owner, range);
        pilotVelocity = step.velocity();
        Vec3 next = step.position();
        setPos(next.x, next.y, next.z);
        if (rover()) setOnGround(pilotVelocity.y == 0 && !level().noCollision(this, getBoundingBox().move(0, -.06, 0)));
        setDeltaMovement(Vec3.ZERO);
    }

    @Override public void travel(Vec3 movement) { }
    @Override protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(TURRET_YAW, 0f);
        entityData.define(TURRET_PITCH, 0f);
    }

    @Override public void tick() {
        super.tick();
        if (!level().isClientSide || !rover()) return;
        wheels.move(position(), getYRot());
        lastTurretYaw = turretInitialized ? renderedTurretYaw : turretYaw();
        lastTurretPitch = turretInitialized ? renderedTurretPitch : turretPitch();
        renderedTurretYaw = turretYaw();
        renderedTurretPitch = turretPitch();
        turretInitialized = true;
    }

    void followSight(StreakNetwork.PilotInput input) {
        turnTurretToward(RoverMotion.desiredGunDirection(this, input.yaw(), input.pitch()), input.yaw());
    }

    boolean turnTurretToward(Vec3 aim, float fallbackYaw) {
        float yaw = aim.horizontalDistanceSqr() < 1e-8 ? fallbackYaw : (float) Math.toDegrees(Math.atan2(-aim.x, aim.z));
        float pitch = (float) Math.toDegrees(Math.atan2(-aim.y, aim.horizontalDistance()));
        setTurretAngles(RoverMotion.traverseYaw(turretYaw(), yaw), RoverMotion.traversePitch(turretPitch(), pitch));
        return Math.abs(Mth.wrapDegrees(turretYaw() - yaw)) < .001f && Math.abs(turretPitch() - pitch) < .001f;
    }

    void setTurretAngles(float yaw, float pitch) {
        entityData.set(TURRET_YAW, yaw);
        entityData.set(TURRET_PITCH, pitch);
    }

    float turretYaw() { return entityData.get(TURRET_YAW); }
    float turretPitch() { return entityData.get(TURRET_PITCH); }
    float turretYaw(float partial) { return turretInitialized ? Mth.rotLerp(partial, lastTurretYaw, renderedTurretYaw) : turretYaw(); }
    float turretPitch(float partial) { return turretInitialized ? Mth.lerp(partial, lastTurretPitch, renderedTurretPitch) : turretPitch(); }
    RoverMotion.Wheels wheels() { return wheels; }

    Vec3 pilotVelocity() { return pilotVelocity; }
    DroneMotion.Step motion(Vec3 at, Vec3 velocity, float hullYaw, StreakNetwork.PilotInput input, AABB area, Vec3 owner, int range) {
        return rover() ? RoverMotion.step(this, at, velocity, hullYaw, input, area, owner, range)
                : DroneMotion.step(this, at, velocity, input, area, owner, range);
    }

    boolean rover() { return getType() == KillstreakMod.ROVER.get(); }
    boolean armed() { return getType() == KillstreakMod.ATTACK_DRONE.get(); }
    float recoil(float partial) { return Math.max(0, 1 - (tickCount + partial - firedAt) / 3f); }
    @Override public void handleEntityEvent(byte event) {
        if (event == 90) firedAt = tickCount;
        else super.handleEntityEvent(event);
    }
    @Override public boolean isPushable() { return false; }
    @Override public boolean removeWhenFarAway(double distance) { return false; }
    @Override public void kill() { discard(); }

    @Override public boolean hurt(DamageSource source, float amount) {
        return !level().isClientSide && StreakService.canDamageAircraft(this, source) && super.hurt(source, amount);
    }

    @Override public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }
}
