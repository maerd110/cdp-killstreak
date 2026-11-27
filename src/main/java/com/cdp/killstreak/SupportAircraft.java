package com.cdp.killstreak;

import net.minecraft.Util;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkHooks;

final class SupportAircraft extends Mob {
    private int firedAt = -100, firingCannon = -1;
    private long flashAt;
    private Vec3 flashDirection = Vec3.ZERO;
    SupportAircraft(EntityType<? extends SupportAircraft> type, Level level) {
        super(type, level);
        setNoAi(true);
        setNoGravity(true);
    }

    static AttributeSupplier.Builder attributes(double health) {
        return Mob.createMobAttributes().add(Attributes.MAX_HEALTH, health).add(Attributes.MOVEMENT_SPEED, 0);
    }

    boolean gunship() { return getType() == KillstreakMod.GUNSHIP.get(); }

    boolean strikeJet() { return getType() == KillstreakMod.STRIKE_JET.get(); }
    boolean strikeBomb() { return getType() == KillstreakMod.STRIKE_BOMB.get(); }

    void fly(Vec3 next) {
        Vec3 movement = next.subtract(position());
        faceFlight(movement);
        setPos(next.x, next.y, next.z);
        setDeltaMovement(Vec3.ZERO);
    }

    void faceFlight(Vec3 movement) {
        if (movement.horizontalDistanceSqr() > .0001) {
            float yaw = (float) Math.toDegrees(Math.atan2(-movement.x, movement.z));
            setYRot(yaw);
            setYBodyRot(yaw);
            setYHeadRot(yaw);
        }
        if (strikeBomb()) setXRot((float) -Math.toDegrees(Math.atan2(movement.y, movement.horizontalDistance())));
    }

    void hoverAt(Vec3 next, float yaw) {
        setYRot(yaw);
        setYBodyRot(yaw);
        setYHeadRot(yaw);
        setPos(next.x, next.y, next.z);
        setDeltaMovement(Vec3.ZERO);
    }

    void health(int amount) { StreakService.setAircraftHealth(this, amount); }

    void showMuzzleFlash(Vec3 direction) {
        flashAt = Util.getMillis();
        flashDirection = direction;
    }

    Vec3 muzzleFlash() { return Util.getMillis() - flashAt <= 95 ? flashDirection : Vec3.ZERO; }

    float recoil(int cannon, float partial) {
        return firingCannon == cannon ? Math.max(0, 1 - (tickCount + partial - firedAt) / (cannon == 2 ? 8f : 4f)) : 0;
    }

    @Override public void handleEntityEvent(byte event) {
        if (event >= 91 && event <= 93) {
            firingCannon = event - 91;
            firedAt = tickCount;
        } else super.handleEntityEvent(event);
    }

    @Override public void travel(Vec3 input) {}
    @Override public boolean isPushable() { return false; }
    @Override public boolean removeWhenFarAway(double distance) { return false; }
    @Override public void kill() { discard(); }
    @Override public boolean hurt(DamageSource source, float amount) {
        return !level().isClientSide && (gunship() ? StreakService.canDamageAircraft(this, source)
                : SupportService.canDamageHelicopter(this, source)) && super.hurt(source, amount);
    }
    @Override public Packet<ClientGamePacketListener> getAddEntityPacket() { return NetworkHooks.getEntitySpawningPacket(this); }
}
