package com.cdp.killstreak;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

import java.util.Comparator;
import java.util.List;

@Mod.EventBusSubscriber(modid = KillstreakMod.ID, value = Dist.CLIENT)
public final class StreakClient {
    static final int ICON_SIZE = 128;
    private static final int TILE = 28;
    private static final int GAP = 4;
    private static final int BAR_WIDTH = 3;
    private static final int ACTIVE = 0xFFE0C788;
    private static StreakNetwork.View state = StreakNetwork.View.CLEAR;
    private static List<StreakNetwork.RewardView> orderedRewards = List.of();
    private static StreakNetwork.RewardView bonus;

    private StreakClient() {}

    static void update(StreakNetwork.View view) {
        boolean changedEntity = state.entityId() != view.entityId();
        boolean hadRemoteView = hasRemoteView();
        if (changedEntity || hadRemoteView && view.phase() == RemotePhase.ROVER_AUTO) {
            DroneCamera.close(Minecraft.getInstance());
            MissileTargetHud.clear();
            FlightEffects.clear();
            AerialHud.clear();
        }
        if (changedEntity) RewardCallInClient.remoteChanged(view.phase(), view.entityId(), hadRemoteView);
        state = view;
        bonus = view.rewards().stream().filter(reward -> reward.slot() == CarePackageService.BONUS_SLOT)
                .findFirst().orElse(null);
        orderedRewards = view.rewards().stream().filter(reward -> reward.slot() < CarePackageService.BONUS_SLOT)
                .sorted(Comparator.comparingInt(StreakNetwork.RewardView::threshold)
                .thenComparingInt(StreakNetwork.RewardView::slot)).toList();
        ClientRewardInput.syncLocks();
    }

    static int remoteEntityId() { return state.entityId(); }
    static boolean hasRemoteView() { return state.entityId() >= 0 && state.phase() != RemotePhase.ROVER_AUTO; }
    static boolean roverAutonomous() { return state.phase() == RemotePhase.ROVER_AUTO; }
    static void resumeRover() { if (roverAutonomous()) StreakNetwork.use(state.activeSlot()); }
    static RemotePhase remotePhase() { return state.phase(); }
    static int remoteSeconds() { return state.seconds(); }
    static int remoteAmmo() { return state.ammo(); }
    static int remoteWeapon() { return state.weapon(); }
    static int remoteCooldown() { return state.cooldown(); }
    static int cannonAmmo(int index) { return state.cannons().at(index); }
    static boolean hasSlots() { return !orderedRewards.isEmpty(); }
    static boolean hasBonus() { return bonus != null; }
    static boolean canClaimInfectionDrop() { return state.canClaimInfectionDrop(); }

    static ResourceLocation rewardIcon(ResourceLocation reward) {
        return new ResourceLocation(reward.getNamespace(), "textures/gui/reward/" + reward.getPath() + ".png");
    }

    static boolean handleSlot(int position) {
        if (position < 0 || position >= orderedRewards.size()) return false;
        return useReward(orderedRewards.get(position));
    }

    static boolean handleBonus() { return bonus != null && useReward(bonus); }

    private static boolean useReward(StreakNetwork.RewardView reward) {
        if (!reward.available() && !(roverAutonomous() && reward.slot() == state.activeSlot())) return false;
        if (reward.id().equals(StreakRewards.MORTAR.id())) {
            int request = RewardCallInClient.requestGuide();
            if (request == 0) return false;
            StreakNetwork.use(reward.slot(), request);
        } else {
            StreakNetwork.use(reward.slot());
        }
        return true;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        var client = Minecraft.getInstance();
        if (hasRemoteView()) DroneCamera.tick(client, state.entityId());
        RewardCallInClient.tick(client);
        ClientRewardInput.updateGuideAim(client);
        FlightAudio.tick(client);
        CarePackageClient.tick(client);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        update(StreakNetwork.View.CLEAR);
        RewardCallInClient.receive(null, 0);
        BackpackRewardsScreen.receiveTiers(List.of());
        UavRadarClient.receive(UavRadarPacket.CLEAR);
        CarePackageClient.clear();
        FlightAudio.close(Minecraft.getInstance());
    }

    private static void draw(ForgeGui gui, GuiGraphics graphics, float partialTick, int width, int height) {
        var client = Minecraft.getInstance();
        if (client.player == null || client.options.hideGui) return;
        GunshipBlast.draw(graphics, width, height);
        if (DroneCamera.active()) {
            if (state.phase() == RemotePhase.GUNSHIP) GunshipHud.draw(graphics, width, height, partialTick);
            else MissileHud.draw(graphics, width, height, partialTick);
            if (state.phase() != RemotePhase.GUNSHIP || DroneCamera.gunshipIntro() >= 1) {
                FlightEffects.draw(graphics, width, height);
            }
            RewardNotices.draw(graphics, width, height);
            if (state.phase() == RemotePhase.GUNSHIP) GunshipHud.drawCrewSubtitle(graphics, width, height);
            return;
        }
        RewardCallInClient.drawTabletReturnFade(graphics, width, height);
        RewardNotices.draw(graphics, width, height);
        if (roverAutonomous()) {
            var prompt = Component.translatable("hud.cdp_killstreak.rover.resume",
                    ClientRewardInput.ROVER_RESUME.getTranslatedKeyMessage(), state.seconds());
            graphics.drawCenteredString(client.font, prompt, width / 2, height - 57, 0xFFD2E1D6);
        }
        if (RewardCallInClient.guiding()) RewardCallInClient.drawGuideHud(graphics, width, height);
        CarePackageClient.draw(graphics, width, height);
        int countdownBottom = CarePackageClient.drawDropCountdown(graphics, width, state.infectionDropSeconds());
        int count = orderedRewards.size();
        int visible = count + (bonus == null ? 0 : 1);
        if (visible == 0) return;
        int bottom = height * 5 / 6;
        int tile = Math.min(TILE, (bottom - countdownBottom - 6 - GAP * (visible - 1)) / visible);
        if (tile < 8) return;
        int barX = width - BAR_WIDTH - 7;
        int left = barX - GAP - tile;
        if (count > 0) drawProgress(graphics, barX, bottom, tile);
        for (int i = 0; i < visible; i++) {
            boolean delivered = i == count;
            var reward = delivered ? bonus : orderedRewards.get(i);
            int y = bottom - tile - (tile + GAP) * i;
            boolean active = reward.slot() == state.activeSlot();
            int edge = active ? ACTIVE : reward.available() ? 0xDAF1E7BC : 0x925B6363;
            int background = active ? 0xCB4C4028 : reward.available() ? 0xCB38402F : 0xAD191D21;
            if (delivered) {
                edge = 0xFFEDBD69;
                background = 0xDE4F3D25;
            }
            graphics.fill(left, y, left + tile, y + tile, background);
            graphics.renderOutline(left, y, tile, tile, edge);
            ResourceLocation icon = rewardIcon(reward.id());
            float opacity = active || reward.available() ? 1f : reward.spent() ? 0.32f : 0.64f;
            int iconSize = Math.min(22, tile - 4);
            int inset = (tile - iconSize) / 2;
            RenderSystem.enableBlend();
            graphics.setColor(1f, 1f, 1f, opacity);
            graphics.blit(icon, left + inset, y + inset, iconSize, iconSize, 0, 0, ICON_SIZE, ICON_SIZE, ICON_SIZE, ICON_SIZE);
            graphics.setColor(1f, 1f, 1f, 1f);
            RenderSystem.disableBlend();
            String shortcut = (delivered ? ClientRewardInput.CARE_BONUS : ClientRewardInput.SLOTS.get(i))
                    .getTranslatedKeyMessage().getString();
            if (client.font.width(shortcut) <= 19) {
                graphics.drawString(client.font, shortcut, left - client.font.width(shortcut) - 4,
                        y + (tile - client.font.lineHeight) / 2, edge, true);
            }
        }
    }

    private static void drawProgress(GuiGraphics graphics, int x, int bottom, int tile) {
        int top = bottom - tile / 2 - (tile + GAP) * (orderedRewards.size() - 1);
        int fillTop = bottom;
        int previousTier = 0;
        int previousMark = bottom;
        graphics.fill(x, top, x + BAR_WIDTH, bottom, 0xC3191D21);
        for (int i = 0; i < orderedRewards.size(); i++) {
            int tier = orderedRewards.get(i).threshold();
            int mark = bottom - tile / 2 - (tile + GAP) * i;
            if (state.streak() >= previousTier) {
                float progress = Mth.clamp((state.streak() - previousTier) / (float) Math.max(1, tier - previousTier), 0, 1);
                fillTop = Mth.lerpInt(progress, previousMark, mark);
            }
            previousTier = tier;
            previousMark = mark;
        }
        if (fillTop < bottom) graphics.fill(x, fillTop, x + BAR_WIDTH, bottom, ACTIVE);
        for (int i = 0; i < orderedRewards.size(); i++) {
            int mark = bottom - tile / 2 - (tile + GAP) * i;
            graphics.fill(x - 2, mark, x + BAR_WIDTH + 1, mark + 1, mark >= fillTop ? ACTIVE : 0xCC8B9390);
        }
    }

    @SubscribeEvent
    public static void focusRemoteView(RenderGuiOverlayEvent.Pre event) {
        if (!DroneCamera.active()) return;
        var overlay = event.getOverlay().id();
        if (overlay.equals(KillstreakMod.id("streak_rewards"))) return;
        if (overlay.getNamespace().equals("minecraft") && (overlay.getPath().equals("chat_panel")
                || overlay.getPath().equals("subtitles") || overlay.getPath().equals("debug_text"))) return;
        event.setCanceled(true);
    }

    @Mod.EventBusSubscriber(modid = KillstreakMod.ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Registration {
        @SubscribeEvent public static void setup(FMLClientSetupEvent event) {
            event.enqueueWork(UavRadarClient::register);
        }

        @SubscribeEvent public static void registerReloadListeners(RegisterClientReloadListenersEvent event) {
            event.registerReloadListener((ResourceManagerReloadListener) HindModel::reload);
            event.registerReloadListener((ResourceManagerReloadListener) EquipmentModel::reload);
        }

        @SubscribeEvent public static void registerOverlay(RegisterGuiOverlaysEvent event) {
            event.registerAboveAll("streak_rewards", StreakClient::draw);
        }
        @SubscribeEvent public static void registerRenderer(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(KillstreakMod.DRONE.get(), BombDroneRenderer::new);
            event.registerEntityRenderer(KillstreakMod.ATTACK_DRONE.get(), BombDroneRenderer::new);
            event.registerEntityRenderer(KillstreakMod.ROVER.get(), BombDroneRenderer::new);
            event.registerEntityRenderer(KillstreakMod.STRIKE_JET.get(), SupportAircraftRenderer::new);
            event.registerEntityRenderer(KillstreakMod.STRIKE_BOMB.get(), SupportAircraftRenderer::new);
            event.registerEntityRenderer(KillstreakMod.UAV.get(), UavAircraftRenderer::new);
            event.registerEntityRenderer(KillstreakMod.MISSILE.get(), MissileRenderer::new);
            event.registerEntityRenderer(KillstreakMod.HELICOPTER.get(), SupportAircraftRenderer::new);
            event.registerEntityRenderer(KillstreakMod.GUNSHIP.get(), SupportAircraftRenderer::new);
            event.registerEntityRenderer(KillstreakMod.CARE_MARKER.get(), CarePackageRenderer::new);
            event.registerEntityRenderer(KillstreakMod.CARE_CARRIER.get(), CarePackageRenderer::new);
            event.registerEntityRenderer(KillstreakMod.CARE_CRATE.get(), CarePackageRenderer::new);
        }
    }
}
