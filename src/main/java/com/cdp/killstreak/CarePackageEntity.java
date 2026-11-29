package com.cdp.killstreak;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkHooks;

final class CarePackageEntity extends Entity {
    enum Stage { MARKER, CARRYING, DEPARTING, FALLING, LANDED, OPENING }

    private static final EntityDataAccessor<Byte> STAGE =
            SynchedEntityData.defineId(CarePackageEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Float> ROLL =
            SynchedEntityData.defineId(CarePackageEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> SURVIVORS_ONLY =
            SynchedEntityData.defineId(CarePackageEntity.class, EntityDataSerializers.BOOLEAN);

    private Vec3 destination;
    private float targetYaw, targetPitch, roll, previousRoll;
    private int interpolation;
    private int stageAge;
    private Stage lastStage;

    CarePackageEntity(EntityType<? extends CarePackageEntity> type, Level level) {
        super(type, level);
        setNoGravity(true);
        noPhysics = true;
    }

    @Override protected void defineSynchedData() {
        entityData.define(STAGE, (byte) Stage.MARKER.ordinal());
        entityData.define(ROLL, 0f);
        entityData.define(SURVIVORS_ONLY, false);
    }

    Stage stage() { return Stage.values()[entityData.get(STAGE)]; }
    void stage(Stage stage) { entityData.set(STAGE, (byte) stage.ordinal()); }
    boolean carrier() { return stage() == Stage.CARRYING || stage() == Stage.DEPARTING; }
    boolean claimable() { return stage() == Stage.LANDED; }
    boolean survivorsOnly() { return entityData.get(SURVIVORS_ONLY); }
    void restrictToSurvivors() { entityData.set(SURVIVORS_ONLY, true); }
    float roll(float partial) { return Mth.lerp(partial, previousRoll, roll); }
    float stageAge(float partial) { return stageAge + partial; }

    void pose(Vec3 position, float yaw, float pitch, float bank) {
        setPos(position.x, position.y, position.z);
        setYRot(yaw);
        setXRot(pitch);
        entityData.set(ROLL, bank);
    }

    @Override public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps, boolean teleport) {
        destination = new Vec3(x, y, z);
        targetYaw = yaw;
        targetPitch = pitch;
        interpolation = Math.max(1, Math.min(steps, 2));
    }

    @Override public void tick() {
        super.tick();
        Stage stage = stage();
        if (lastStage != stage) {
            stageAge = 0;
            lastStage = stage;
        } else stageAge++;
        if (!level().isClientSide) return;
        if (interpolation > 0) {
            Vec3 next = position().lerp(destination, 1.0 / interpolation);
            setPos(next.x, next.y, next.z);
            setYRot(Mth.rotLerp(1f / interpolation, getYRot(), targetYaw));
            setXRot(Mth.rotLerp(1f / interpolation, getXRot(), targetPitch));
            interpolation--;
        }
        previousRoll = roll;
        roll = Mth.lerp(.52f, roll, entityData.get(ROLL));
    }

    @Override protected void readAdditionalSaveData(CompoundTag tag) {}
    @Override protected void addAdditionalSaveData(CompoundTag tag) {}
    @Override public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }
}
