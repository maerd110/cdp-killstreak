package com.cdp.killstreak;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.List;
import java.util.ArrayList;

final class StreakNetwork {
    private static final String VERSION = "35";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(KillstreakMod.id("play"),
            () -> VERSION, VERSION::equals, VERSION::equals);

    private StreakNetwork() {}

    static void register() {
        CHANNEL.messageBuilder(Use.class, 0, NetworkDirection.PLAY_TO_SERVER)
                .encoder((message, buffer) -> {
                    buffer.writeByte(message.slot());
                    buffer.writeVarInt(message.guideRequest());
                })
                .decoder(buffer -> new Use(buffer.readUnsignedByte(), buffer.readVarInt()))
                .consumerMainThread((message, context) -> {
                    ServerPlayer sender = context.get().getSender();
                    if (sender != null) StreakService.use(sender, message.slot(), message.guideRequest());
                }).add();
        CHANNEL.messageBuilder(PilotInput.class, 1, NetworkDirection.PLAY_TO_SERVER)
                .encoder(PilotInput::write).decoder(PilotInput::read)
                .consumerMainThread((message, context) -> {
                    ServerPlayer sender = context.get().getSender();
                    if (sender != null) StreakService.input(sender, message);
                }).add();
        CHANNEL.messageBuilder(View.class, 2, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(View::write).decoder(View::read)
                .consumerMainThread((message, context) ->
                        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> StreakClient.update(message))).add();
        CHANNEL.messageBuilder(Primary.class, 3, NetworkDirection.PLAY_TO_SERVER)
                .encoder((message, buffer) -> message.phase().write(buffer)).decoder(buffer -> new Primary(RemotePhase.read(buffer)))
                .consumerMainThread((message, context) -> {
                    ServerPlayer sender = context.get().getSender();
                    if (sender != null) StreakService.primary(sender, message.phase());
                }).add();
        CHANNEL.messageBuilder(ConfigView.class, 4, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ConfigView::write).decoder(ConfigView::read)
                .consumerMainThread((message, context) ->
                        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> RewardConfigScreen.receive(message))).add();
        CHANNEL.messageBuilder(SaveConfig.class, 5, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SaveConfig::write).decoder(SaveConfig::read)
                .consumerMainThread((message, context) -> {
                    ServerPlayer sender = context.get().getSender();
                    if (sender != null) RewardConfigTool.save(sender, message);
                }).add();
        CHANNEL.messageBuilder(BackpackRequest.class, 6, NetworkDirection.PLAY_TO_SERVER)
                .encoder((message, buffer) -> buffer.writeVarInt(message.backpack()))
                .decoder(buffer -> new BackpackRequest(buffer.readVarInt()))
                .consumerMainThread((message, context) -> {
                    ServerPlayer sender = context.get().getSender();
                    if (sender != null) BackpackRewards.open(sender, message.backpack());
                }).add();
        CHANNEL.messageBuilder(BackpackSet.class, 7, NetworkDirection.PLAY_TO_SERVER)
                .encoder(BackpackSet::write).decoder(BackpackSet::read)
                .consumerMainThread((message, context) -> {
                    ServerPlayer sender = context.get().getSender();
                    if (sender != null) BackpackRewards.save(sender, message);
                }).add();
        CHANNEL.messageBuilder(BackpackView.class, 8, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(BackpackView::write).decoder(BackpackView::read)
                .consumerMainThread((message, context) ->
                        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> BackpackRewardsScreen.receive(message))).add();
        CHANNEL.messageBuilder(FlightFrame.class, 9, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(FlightFrame::write).decoder(FlightFrame::read)
                .consumerMainThread((message, context) ->
                        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> DroneCamera.receive(message))).add();
        CHANNEL.messageBuilder(UavRadarPacket.class, 10, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(UavRadarPacket::write).decoder(UavRadarPacket::read)
                .consumerMainThread((message, context) ->
                        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> UavRadarClient.receive(message))).add();
        CHANNEL.messageBuilder(RewardTiers.class, 11, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(RewardTiers::write).decoder(RewardTiers::read)
                .consumerMainThread((message, context) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> BackpackRewardsScreen.receiveTiers(message.choices()))).add();
        CHANNEL.messageBuilder(CallIn.class, 12, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((message, buffer) -> buffer.writeResourceLocation(message.reward()).writeVarInt(message.ticks()).writeVarInt(message.guideRequest()))
                .decoder(buffer -> new CallIn(buffer.readResourceLocation(), buffer.readVarInt(), buffer.readVarInt()))
                .consumerMainThread((message, context) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> RewardCallInClient.receive(message.reward(), message.ticks(), message.guideRequest()))).add();
        CHANNEL.messageBuilder(Radio.class, 13, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((message, buffer) -> {
                    buffer.writeResourceLocation(message.reward()).writeBoolean(message.ally());
                    buffer.writeUtf(message.user(), 64);
                })
                .decoder(buffer -> new Radio(buffer.readResourceLocation(), buffer.readBoolean(), buffer.readUtf(64)))
                .consumerMainThread((message, context) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> RewardCallInClient.announce(message.reward(), message.ally(), message.user()))).add();
        CHANNEL.messageBuilder(MissileTargets.class, 14, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(MissileTargets::write).decoder(MissileTargets::read)
                .consumerMainThread((message, context) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> MissileTargetHud.receive(message))).add();
        CHANNEL.messageBuilder(CycleCannon.class, 15, NetworkDirection.PLAY_TO_SERVER)
                .encoder((message, buffer) -> {}).decoder(buffer -> new CycleCannon())
                .consumerMainThread((message, context) -> {
                    var player = context.get().getSender();
                    if (player != null) StreakService.cycleCannon(player);
                }).add();
        CHANNEL.messageBuilder(ShotFx.class, 16, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ShotFx::write).decoder(ShotFx::read)
                .consumerMainThread((message, context) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> FlightEffects.receive(message))).add();
        CHANNEL.messageBuilder(GuideAim.class, 17, NetworkDirection.PLAY_TO_SERVER)
                .encoder((message, buffer) -> buffer.writeBoolean(message.held()))
                .decoder(buffer -> new GuideAim(buffer.readBoolean()))
                .consumerMainThread((message, context) -> {
                    var sender = context.get().getSender();
                    if (sender != null) StreakService.aimGuide(sender, message.held());
                }).add();
        CHANNEL.messageBuilder(RotorFeed.class, 18, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((message, buffer) -> {
                    buffer.writeVarInt(message.entity()).writeDouble(message.position().x)
                            .writeDouble(message.position().y).writeDouble(message.position().z).writeBoolean(message.hostile());
                    buffer.writeEnum(message.kind()).writeFloat(message.activity());
                })
                .decoder(buffer -> new RotorFeed(buffer.readVarInt(),
                        new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()), buffer.readBoolean(),
                        buffer.readEnum(VehicleSoundKind.class), buffer.readFloat()))
                .consumerMainThread((message, context) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> FlightAudio.receiveRotor(message))).add();
        CHANNEL.messageBuilder(MortarTrail.class, 19, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(MortarTrail::write).decoder(MortarTrail::read)
                .consumerMainThread((message, context) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> MortarTrailParticle.emit(message.from(), message.to()))).add();
        CHANNEL.messageBuilder(StowGuide.class, 20, NetworkDirection.PLAY_TO_SERVER)
                .encoder((message, buffer) -> {}).decoder(buffer -> new StowGuide())
                .consumerMainThread((message, context) -> {
                    var sender = context.get().getSender();
                    if (sender != null) StreakService.stowGuide(sender);
                }).add();
        CHANNEL.messageBuilder(CareClaim.class, 21, NetworkDirection.PLAY_TO_SERVER)
                .encoder((message, buffer) -> buffer.writeVarInt(message.entity()))
                .decoder(buffer -> new CareClaim(buffer.readVarInt()))
                .consumerMainThread((message, context) -> {
                    var player = context.get().getSender();
                    if (player != null) CarePackageService.claimInput(player, message.entity());
                }).add();
        CHANNEL.messageBuilder(CareProgress.class, 22, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((message, buffer) -> buffer.writeVarInt(message.entity()).writeByte(message.elapsed()).writeByte(message.required()))
                .decoder(buffer -> new CareProgress(buffer.readVarInt(), buffer.readUnsignedByte(), buffer.readUnsignedByte()))
                .consumerMainThread((message, context) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> CarePackageClient.progress(message.entity(), message.elapsed(), message.required()))).add();
        CHANNEL.messageBuilder(CareMotion.class, 23, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((message, buffer) -> {}).decoder(buffer -> new CareMotion())
                .consumerMainThread((message, context) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> RewardCallInClient::beginMarkerThrow)).add();
        CHANNEL.messageBuilder(StowMarker.class, 24, NetworkDirection.PLAY_TO_SERVER)
                .encoder((message, buffer) -> {}).decoder(buffer -> new StowMarker())
                .consumerMainThread((message, context) -> {
                    var player = context.get().getSender();
                    if (player != null) StreakService.stowMarker(player);
                }).add();
        CHANNEL.messageBuilder(CareSmoke.class, 25, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((message, buffer) -> buffer.writeDouble(message.ground().x).writeDouble(message.ground().y)
                        .writeDouble(message.ground().z).writeBoolean(message.ally()))
                .decoder(buffer -> new CareSmoke(new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()),
                        buffer.readBoolean()))
                .consumerMainThread((message, context) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> CareSmokeParticle.emit(message.ground(), message.ally()))).add();
        CHANNEL.messageBuilder(MortarImpact.class, 26, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((message, buffer) -> buffer.writeDouble(message.center().x).writeDouble(message.center().y)
                        .writeDouble(message.center().z).writeFloat(message.distanceSquared()).writeBoolean(message.damaged()).writeFloat(message.lethalRadius()))
                .decoder(buffer -> new MortarImpact(new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()),
                        buffer.readFloat(), buffer.readBoolean(), buffer.readFloat()))
                .consumerMainThread((message, context) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> {
                            MortarCameraShake.start(message);
                            MortarShockwaveParticle.emit(message.center());
                        })).add();
    }

    static void send(ServerPlayer player, View view) { CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), view); }
    static void use(int slot) { use(slot, 0); }
    static void use(int slot, int guideRequest) { CHANNEL.sendToServer(new Use(slot, guideRequest)); }
    static void primary() {
        var phase = RewardCallInClient.marker() ? RemotePhase.MARKER
                : RewardCallInClient.guiding() ? RemotePhase.GUIDE : StreakClient.remotePhase();
        CHANNEL.sendToServer(new Primary(phase));
    }
    static void stowMarker() { CHANNEL.sendToServer(new StowMarker()); }
    static void careClaim(int target) { CHANNEL.sendToServer(new CareClaim(target)); }
    static void careMotion(ServerPlayer player) { CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new CareMotion()); }
    static void careProgress(ServerPlayer player, int entity, int elapsed, int required) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new CareProgress(entity, elapsed, required));
    }
    static void careSmoke(ServerPlayer player, Vec3 ground, boolean ally) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new CareSmoke(ground, ally));
    }
    static void cycleCannon() { CHANNEL.sendToServer(new CycleCannon()); }
    static void aimGuide(boolean held) { CHANNEL.sendToServer(new GuideAim(held)); }
    static void stowGuide() { CHANNEL.sendToServer(new StowGuide()); }
    static void pilot(PilotInput input) { CHANNEL.sendToServer(input); }
    static void sendConfig(ServerPlayer player, ConfigView view) { CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), view); }
    static void saveConfig(SaveConfig config) { CHANNEL.sendToServer(config); }
    static void requestBackpack(int id) { CHANNEL.sendToServer(new BackpackRequest(id)); }
    static void saveBackpack(BackpackSet settings) { CHANNEL.sendToServer(settings); }
    static void sendBackpack(ServerPlayer player, BackpackView view) { CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), view); }
    static void sendFlight(ServerPlayer player, FlightFrame frame) { CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), frame); }
    static void sendTargets(ServerPlayer player, MissileTargets targets) { CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), targets); }
    static void shotFx(ServerPlayer player, ShotFx effect) { CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), effect); }
    static void helicopterShot(net.minecraft.world.entity.Entity helicopter, ShotFx effect) {
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> helicopter), effect);
    }
    static void sendRotor(ServerPlayer player, RotorFeed feed) { CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), feed); }
    static void sendMortarTrail(ServerPlayer player, MortarTrail trail) { CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), trail); }
    static void sendMortarImpact(ServerPlayer player, MortarImpact impact) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), impact);
    }
    static void sendRadar(ServerPlayer player, UavRadarPacket view) { CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), view); }
    static void sendRewardTiers(ServerPlayer player, List<Choice> choices) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new RewardTiers(choices));
    }
    static void sendCallIn(ServerPlayer player, ResourceLocation reward, int ticks, int guideRequest) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new CallIn(reward, ticks, guideRequest));
    }
    static void announce(ServerPlayer player, ResourceLocation reward, boolean ally, String user) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new Radio(reward, ally, user));
    }

    record MortarImpact(Vec3 center, float distanceSquared, boolean damaged, float lethalRadius) {}
    record MortarTrail(Vec3 from, Vec3 to) {
        void write(FriendlyByteBuf buffer) {
            buffer.writeDouble(from.x).writeDouble(from.y).writeDouble(from.z);
            buffer.writeFloat((float) (to.x - from.x)).writeFloat((float) (to.y - from.y)).writeFloat((float) (to.z - from.z));
        }

        static MortarTrail read(FriendlyByteBuf buffer) {
            var from = new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
            return new MortarTrail(from, from.add(buffer.readFloat(), buffer.readFloat(), buffer.readFloat()));
        }
    }

    record Use(int slot, int guideRequest) {}
    record Primary(RemotePhase phase) {}
    record CycleCannon() {}
    record GuideAim(boolean held) {}
    record StowGuide() {}
    private record CareClaim(int entity) {}
    private record CareProgress(int entity, int elapsed, int required) {}
    private record CareMotion() {}
    private record StowMarker() {}
    private record CareSmoke(Vec3 ground, boolean ally) {}
    enum VehicleSoundKind {
        HELICOPTER(320), DRONE(66), ATTACK_DRONE(80), ROVER(72), CARGO(90);

        final int range;

        VehicleSoundKind(int range) { this.range = range; }

        static VehicleSoundKind of(net.minecraft.world.entity.Entity craft) {
            if (craft.getType() == KillstreakMod.HELICOPTER.get()) return HELICOPTER;
            if (craft instanceof BombDrone drone) return drone.rover() ? ROVER : drone.armed() ? ATTACK_DRONE : DRONE;
            return null;
        }
    }

    record RotorFeed(int entity, Vec3 position, boolean hostile, VehicleSoundKind kind, float activity) {}
    record ShotFx(int entity, int weapon, Vec3 origin, Vec3 aim, boolean impact, boolean hit, boolean explosive) {
        void write(FriendlyByteBuf buffer) {
            buffer.writeVarInt(entity).writeByte(weapon);
            buffer.writeDouble(origin.x).writeDouble(origin.y).writeDouble(origin.z);
            buffer.writeDouble(aim.x).writeDouble(aim.y).writeDouble(aim.z);
            buffer.writeBoolean(impact).writeBoolean(hit).writeBoolean(explosive);
        }

        static ShotFx read(FriendlyByteBuf buffer) {
            return new ShotFx(buffer.readVarInt(), buffer.readByte(),
                    new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()),
                    new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()),
                    buffer.readBoolean(), buffer.readBoolean(), buffer.readBoolean());
        }
    }
    private record CallIn(ResourceLocation reward, int ticks, int guideRequest) {}
    private record Radio(ResourceLocation reward, boolean ally, String user) {}

    record BackpackRequest(int backpack) {}

    record BackpackSet(int backpack, int slot, String expected, String reward) {
        void write(FriendlyByteBuf buffer) {
            buffer.writeVarInt(backpack).writeByte(slot);
            buffer.writeUtf(expected, 128).writeUtf(reward, 128);
        }

        static BackpackSet read(FriendlyByteBuf buffer) {
            return new BackpackSet(buffer.readVarInt(), buffer.readUnsignedByte(), buffer.readUtf(128), buffer.readUtf(128));
        }
    }

    record Choice(String id, int tier, boolean enabled) {
        void write(FriendlyByteBuf buffer) { buffer.writeUtf(id, 128).writeByte(tier).writeBoolean(enabled); }
        static Choice read(FriendlyByteBuf buffer) { return new Choice(buffer.readUtf(128), buffer.readUnsignedByte(), buffer.readBoolean()); }
    }

    private record RewardTiers(List<Choice> choices) {
        void write(FriendlyByteBuf buffer) { buffer.writeCollection(choices, (data, choice) -> choice.write(data)); }
        static RewardTiers read(FriendlyByteBuf buffer) { return new RewardTiers(buffer.readList(Choice::read)); }
    }

    record BackpackView(int backpack, boolean editable, List<String> slots, List<Choice> choices, String status) {
        void write(FriendlyByteBuf buffer) {
            buffer.writeVarInt(backpack).writeBoolean(editable);
            for (String slot : slots) buffer.writeUtf(slot, 128);
            buffer.writeCollection(choices, (data, choice) -> choice.write(data));
            buffer.writeUtf(status, 32);
        }

        static BackpackView read(FriendlyByteBuf buffer) {
            return new BackpackView(buffer.readVarInt(), buffer.readBoolean(),
                    List.of(buffer.readUtf(128), buffer.readUtf(128), buffer.readUtf(128)),
                    buffer.readList(Choice::read), buffer.readUtf(32));
        }
    }

    record SaveConfig(ResourceLocation reward, List<Double> expected, List<Double> values, boolean expectedEnabled, boolean enabled) {
        void write(FriendlyByteBuf buffer) {
            buffer.writeResourceLocation(reward);
            buffer.writeCollection(expected, (data, number) -> data.writeDouble(number));
            buffer.writeCollection(values, (data, number) -> data.writeDouble(number));
            buffer.writeBoolean(expectedEnabled).writeBoolean(enabled);
        }

        static SaveConfig read(FriendlyByteBuf buffer) {
            return new SaveConfig(buffer.readResourceLocation(), readNumbers(buffer), readNumbers(buffer), buffer.readBoolean(), buffer.readBoolean());
        }

        private static List<Double> readNumbers(FriendlyByteBuf buffer) {
            int size = buffer.readVarInt();
            if (size < 0 || size > 32) throw new IllegalArgumentException("Invalid reward setting count");
            List<Double> result = new ArrayList<>(size);
            for (int i = 0; i < size; i++) result.add(buffer.readDouble());
            return result;
        }
    }

    record NumericSetting(String key, double value, double min, double max, boolean integer) {
        void write(FriendlyByteBuf buffer) {
            buffer.writeUtf(key, 80);
            buffer.writeDouble(value);
            buffer.writeDouble(min);
            buffer.writeDouble(max);
            buffer.writeBoolean(integer);
        }

        static NumericSetting read(FriendlyByteBuf buffer) {
            return new NumericSetting(buffer.readUtf(80), buffer.readDouble(), buffer.readDouble(),
                    buffer.readDouble(), buffer.readBoolean());
        }
    }

    record RewardSettings(ResourceLocation id, List<NumericSetting> settings, boolean enabled) {
        void write(FriendlyByteBuf buffer) {
            buffer.writeResourceLocation(id);
            buffer.writeCollection(settings, (data, setting) -> setting.write(data));
            buffer.writeBoolean(enabled);
        }

        static RewardSettings read(FriendlyByteBuf buffer) {
            return new RewardSettings(buffer.readResourceLocation(), buffer.readList(NumericSetting::read), buffer.readBoolean());
        }
    }

    record ConfigView(boolean open, String status, List<RewardSettings> rewards) {
        void write(FriendlyByteBuf buffer) {
            buffer.writeBoolean(open);
            buffer.writeUtf(status, 40);
            buffer.writeCollection(rewards, (data, reward) -> reward.write(data));
        }

        static ConfigView read(FriendlyByteBuf buffer) {
            return new ConfigView(buffer.readBoolean(), buffer.readUtf(40), buffer.readList(RewardSettings::read));
        }
    }

    record PilotInput(int sequence, int buttons, float yaw, float pitch) {
        PilotInput {
            buttons &= 127;
            yaw = Float.isFinite(yaw) ? Mth.wrapDegrees(yaw) : 0;
            pitch = Float.isFinite(pitch) ? Mth.clamp(pitch, -89, 89) : 0;
        }

        int axis(int positive, int negative) { return ((buttons >> positive) & 1) - ((buttons >> negative) & 1); }
        boolean firing() { return (buttons & 64) != 0; }
        PilotInput stationary() { return new PilotInput(sequence, 0, yaw, pitch); }

        private void write(FriendlyByteBuf buffer) {
            buffer.writeVarInt(sequence).writeByte(buttons);
            buffer.writeFloat(yaw);
            buffer.writeFloat(pitch);
        }

        private static PilotInput read(FriendlyByteBuf buffer) {
            return new PilotInput(buffer.readVarInt(), buffer.readUnsignedByte(), buffer.readFloat(), buffer.readFloat());
        }
    }

    record FlightFrame(int entityId, int sequence, Vec3 position, Vec3 origin, AABB limits, int range,
                       float speed, Vec3 velocity, float hullYaw) {
        void write(FriendlyByteBuf buffer) {
            buffer.writeVarInt(entityId).writeVarInt(sequence);
            buffer.writeDouble(position.x).writeDouble(position.y).writeDouble(position.z);
            buffer.writeDouble(origin.x).writeDouble(origin.y).writeDouble(origin.z);
            buffer.writeFloat(speed);
            buffer.writeFloat((float) velocity.x).writeFloat((float) velocity.y).writeFloat((float) velocity.z);
            buffer.writeFloat(hullYaw);
            buffer.writeBoolean(limits != null);
            if (limits != null) {
                buffer.writeDouble(limits.minX).writeDouble(limits.minY).writeDouble(limits.minZ)
                        .writeDouble(limits.maxX).writeDouble(limits.maxY).writeDouble(limits.maxZ);
                buffer.writeByte(range);
            }
        }

        static FlightFrame read(FriendlyByteBuf buffer) {
            int id = buffer.readVarInt();
            int sequence = buffer.readVarInt();
            var position = new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
            var origin = new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
            float speed = buffer.readFloat();
            Vec3 velocity = new Vec3(buffer.readFloat(), buffer.readFloat(), buffer.readFloat());
            float hullYaw = buffer.readFloat();
            var limits = buffer.readBoolean() ? new AABB(buffer.readDouble(), buffer.readDouble(), buffer.readDouble(),
                    buffer.readDouble(), buffer.readDouble(), buffer.readDouble()) : null;
            return new FlightFrame(id, sequence, position, origin, limits, limits == null ? 0 : buffer.readUnsignedByte(), speed, velocity, hullYaw);
        }
    }

    record RewardView(int slot, ResourceLocation id, int threshold, boolean available, boolean spent) {
        void write(FriendlyByteBuf buffer) {
            buffer.writeByte(slot);
            buffer.writeResourceLocation(id);
            buffer.writeVarInt(threshold);
            buffer.writeBoolean(available);
            buffer.writeBoolean(spent);
        }

        static RewardView read(FriendlyByteBuf buffer) {
            return new RewardView(buffer.readUnsignedByte(), buffer.readResourceLocation(), buffer.readVarInt(), buffer.readBoolean(), buffer.readBoolean());
        }
    }

    record View(int streak, int entityId, int seconds, int activeSlot, RemotePhase phase, List<RewardView> rewards,
                int ammo, int weapon, int cooldown, CannonRounds cannons, boolean canClaimInfectionDrop,
                int infectionDropSeconds) {
        static final View CLEAR = new View(0, -1, 0, -1, RemotePhase.NONE, List.of(), 0, 0, 0, CannonRounds.EMPTY, false, 0);

        private void write(FriendlyByteBuf buffer) {
            buffer.writeVarInt(streak);
            buffer.writeInt(entityId);
            buffer.writeVarInt(seconds);
            buffer.writeByte(activeSlot);
            phase.write(buffer);
            buffer.writeCollection(rewards, (data, reward) -> reward.write(data));
            buffer.writeVarInt(ammo);
            buffer.writeByte(weapon);
            buffer.writeVarInt(cooldown);
            if (phase == RemotePhase.GUNSHIP) cannons.write(buffer);
            buffer.writeBoolean(canClaimInfectionDrop);
            buffer.writeVarInt(infectionDropSeconds);
        }

        private static View read(FriendlyByteBuf buffer) {
            int streak = buffer.readVarInt(), entity = buffer.readInt(), seconds = buffer.readVarInt(), slot = buffer.readByte();
            var phase = RemotePhase.read(buffer);
            var rewards = buffer.readList(RewardView::read);
            int ammo = buffer.readVarInt(), weapon = buffer.readUnsignedByte(), cooldown = buffer.readVarInt();
            return new View(streak, entity, seconds, slot, phase, rewards, ammo, weapon, cooldown,
                    phase == RemotePhase.GUNSHIP ? CannonRounds.read(buffer) : CannonRounds.EMPTY, buffer.readBoolean(),
                    buffer.readVarInt());
        }
    }

    record CannonRounds(int light, int medium, int heavy) {
        static final CannonRounds EMPTY = new CannonRounds(0, 0, 0);

        int at(int cannon) {
            return switch (cannon) {
                case 0 -> light;
                case 1 -> medium;
                default -> heavy;
            };
        }

        private void write(FriendlyByteBuf buffer) { buffer.writeVarInt(light).writeVarInt(medium).writeVarInt(heavy); }
        private static CannonRounds read(FriendlyByteBuf buffer) {
            return new CannonRounds(buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt());
        }
    }

    record Target(int id, Vec3 feet, float width, float height, boolean covered) {
        void write(FriendlyByteBuf buffer) {
            buffer.writeVarInt(id).writeDouble(feet.x).writeDouble(feet.y).writeDouble(feet.z);
            buffer.writeFloat(width).writeFloat(height).writeBoolean(covered);
        }

        static Target read(FriendlyByteBuf buffer) {
            return new Target(buffer.readVarInt(), new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()),
                    buffer.readFloat(), buffer.readFloat(), buffer.readBoolean());
        }
    }

    record MissileTargets(int entityId, List<Target> targets) {
        void write(FriendlyByteBuf buffer) {
            buffer.writeVarInt(entityId).writeCollection(targets, (data, target) -> target.write(data));
        }

        static MissileTargets read(FriendlyByteBuf buffer) { return new MissileTargets(buffer.readVarInt(), buffer.readList(Target::read)); }
    }
}
