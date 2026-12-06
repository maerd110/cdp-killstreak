package com.cdp.killstreak;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.settings.IKeyConflictContext;
import net.minecraftforge.client.settings.KeyModifier;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Mod.EventBusSubscriber(modid = KillstreakMod.ID, value = Dist.CLIENT)
public final class ClientRewardInput {
    private static final Set<InputConstants.Key> CLAIMED_KEYS = new HashSet<>();
    private static boolean locked;
    private static boolean movementLocked;
    private static final IKeyConflictContext REMOTE = new IKeyConflictContext() {
        @Override public boolean isActive() { return locked && Minecraft.getInstance().screen == null; }
        @Override public boolean conflicts(IKeyConflictContext other) { return other == this; }
    };
    private static final IKeyConflictContext REWARD_SLOTS = new IKeyConflictContext() {
        @Override public boolean isActive() { return !locked && Minecraft.getInstance().screen == null && StreakClient.hasSlots(); }
        @Override public boolean conflicts(IKeyConflictContext other) { return other == this; }
    };
    private static final IKeyConflictContext ROVER_AUTO = new IKeyConflictContext() {
        @Override public boolean isActive() {
            return !locked && StreakClient.roverAutonomous() && Minecraft.getInstance().screen == null;
        }
        @Override public boolean conflicts(IKeyConflictContext other) { return other == this; }
    };
    private static final IKeyConflictContext CARE_ACTIVE = new IKeyConflictContext() {
        @Override public boolean isActive() {
            return !locked && Minecraft.getInstance().screen == null && CarePackageClient.inReach() && !StreakClient.hasBonus();
        }
        @Override public boolean conflicts(IKeyConflictContext other) { return other == this; }
    };
    private static final IKeyConflictContext CARE_DELIVERED = new IKeyConflictContext() {
        @Override public boolean isActive() {
            return !locked && Minecraft.getInstance().screen == null && StreakClient.hasBonus();
        }
        @Override public boolean conflicts(IKeyConflictContext other) { return other == this; }
    };
    static final List<KeyMapping> SLOTS = List.of(slot(1, GLFW.GLFW_KEY_3), slot(2, GLFW.GLFW_KEY_4), slot(3, GLFW.GLFW_KEY_5));
    static final KeyMapping PRIMARY = new KeyMapping("key.cdp_killstreak.primary", REMOTE, KeyModifier.NONE,
            InputConstants.Type.MOUSE, GLFW.GLFW_MOUSE_BUTTON_LEFT, "key.categories.cdp_killstreak");
    static final KeyMapping CANNON = new KeyMapping("key.cdp_killstreak.cannon", REMOTE, KeyModifier.NONE,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_R, "key.categories.cdp_killstreak");
    static final KeyMapping GUIDE_AIM = new KeyMapping("key.cdp_killstreak.guide_aim", REMOTE, KeyModifier.NONE,
            InputConstants.Type.MOUSE, GLFW.GLFW_MOUSE_BUTTON_RIGHT, "key.categories.cdp_killstreak");
    static final KeyMapping ROVER_RESUME = new KeyMapping("key.cdp_killstreak.rover_resume", ROVER_AUTO, KeyModifier.NONE,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, "key.categories.cdp_killstreak");
    static final KeyMapping CARE_CLAIM = new KeyMapping("key.cdp_killstreak.care_claim", CARE_ACTIVE, KeyModifier.NONE,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_F, "key.categories.cdp_killstreak");
    static final KeyMapping CARE_BONUS = new KeyMapping("key.cdp_killstreak.care_bonus", CARE_DELIVERED, KeyModifier.NONE,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_6, "key.categories.cdp_killstreak");
    static final KeyMapping CARE_CANCEL = new KeyMapping("key.cdp_killstreak.care_cancel", REMOTE, KeyModifier.NONE,
            InputConstants.Type.MOUSE, GLFW.GLFW_MOUSE_BUTTON_RIGHT, "key.categories.cdp_killstreak");

    private ClientRewardInput() {}

    private static KeyMapping slot(int number, int key) {
        return new KeyMapping("key.cdp_killstreak.slot." + number, REWARD_SLOTS, KeyModifier.NONE,
                InputConstants.Type.KEYSYM, key, "key.categories.cdp_killstreak");
    }

    static void syncLocks() {
        boolean remote = StreakClient.hasRemoteView();
        locked = remote || RewardCallInClient.active();
        boolean nextMovementLock = remote || RewardCallInClient.locksMovement();
        if (movementLocked != nextMovementLock) KeyMapping.releaseAll();
        movementLocked = nextMovementLock;
    }

    static boolean locksLocalPlayer(Entity entity) { return locked && entity == Minecraft.getInstance().player; }

    static boolean primaryHeld() {
        var key = PRIMARY.getKey();
        if (!PRIMARY.isActiveAndMatches(key)) return false;
        // Mouse presses are consumed before vanilla marks the binding as held.
        return key.getType() == InputConstants.Type.MOUSE
                ? GLFW.glfwGetMouseButton(Minecraft.getInstance().getWindow().getWindow(), key.getValue()) == GLFW.GLFW_PRESS
                : PRIMARY.isDown();
    }

    static void updateGuideAim(Minecraft client) {
        if (!RewardCallInClient.guiding()) return;
        var key = GUIDE_AIM.getKey();
        boolean held = client.screen == null && client.isWindowActive() && GUIDE_AIM.isActiveAndMatches(key)
                && (key.getType() == InputConstants.Type.MOUSE
                ? GLFW.glfwGetMouseButton(client.getWindow().getWindow(), key.getValue()) == GLFW.GLFW_PRESS : GUIDE_AIM.isDown());
        setGuideAim(held);
    }

    private static void setGuideAim(boolean held) {
        if (RewardCallInClient.setAiming(held)) StreakNetwork.aimGuide(held);
    }

    @SubscribeEvent
    public static void blockMovement(MovementInputUpdateEvent event) {
        if (!movementLocked || event.getEntity() != Minecraft.getInstance().player) return;
        var input = event.getInput();
        input.forwardImpulse = 0;
        input.leftImpulse = 0;
        input.up = input.down = input.left = input.right = input.jumping = input.shiftKeyDown = false;
        event.getEntity().setSprinting(false);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onInteract(InputEvent.InteractionKeyMappingTriggered event) {
        if (!locked) return;
        event.setCanceled(true);
        event.setSwingHand(false);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void mouse(InputEvent.MouseButton.Pre event) {
        var client = Minecraft.getInstance();
        if (client.screen != null) return;
        int button = event.getButton();
        var key = InputConstants.Type.MOUSE.getOrCreate(button);
        if (event.getAction() == GLFW.GLFW_PRESS && stowForItemSwitch(client, key)) return;
        if (RewardCallInClient.guiding() && GUIDE_AIM.isActiveAndMatches(key)) {
            setGuideAim(event.getAction() == GLFW.GLFW_PRESS);
            event.setCanceled(true);
            return;
        }
        if (event.getAction() != GLFW.GLFW_PRESS) return;
        if (!locked) {
            if (CARE_CLAIM.isActiveAndMatches(key) || handleBonus(key) || resumeRover(key) || handleSlot(key)) event.setCanceled(true);
            return;
        }
        if (RewardCallInClient.marker() && CARE_CANCEL.isActiveAndMatches(key)) {
            StreakNetwork.stowMarker();
            event.setCanceled(true);
        } else if ((StreakClient.remotePhase() == RemotePhase.GUNSHIP || StreakClient.remotePhase().groundControl()) && CANNON.isActiveAndMatches(key)) {
            StreakNetwork.cycleCannon();
            event.setCanceled(true);
        } else if (PRIMARY.isActiveAndMatches(key)) {
            if (!RewardCallInClient.guiding() || RewardCallInClient.aiming()) StreakNetwork.primary();
            event.setCanceled(true);
        } else if (client.options.keyAttack.matchesMouse(button) || client.options.keyUse.matchesMouse(button)
                || client.options.keyPickItem.matchesMouse(button)) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void keyboard(InputEvent.Key event) {
        var client = Minecraft.getInstance();
        var key = InputConstants.getKey(event.getKey(), event.getScanCode());
        int action = event.getAction();
        if (action != GLFW.GLFW_REPEAT) CLAIMED_KEYS.remove(key);
        if (client.screen != null) return;
        if (action == GLFW.GLFW_REPEAT && CLAIMED_KEYS.contains(key)) {
            clearHotbarClicks(client, key);
            return;
        }
        if (action == GLFW.GLFW_PRESS && stowForItemSwitch(client, key)) return;
        if (RewardCallInClient.guiding() && GUIDE_AIM.isActiveAndMatches(key)) {
            setGuideAim(event.getAction() != GLFW.GLFW_RELEASE);
            return;
        }
        if (event.getAction() != GLFW.GLFW_PRESS) return;
        if (CARE_CLAIM.isActiveAndMatches(key)) {
            if (client.options.keySwapOffhand.getKey().equals(key)) clearClicks(client.options.keySwapOffhand);
            return;
        }
        if (locked) {
            if (RewardCallInClient.marker() && CARE_CANCEL.isActiveAndMatches(key)) StreakNetwork.stowMarker();
            else if ((StreakClient.remotePhase() == RemotePhase.GUNSHIP || StreakClient.remotePhase().groundControl()) && CANNON.isActiveAndMatches(key)) StreakNetwork.cycleCannon();
            else if (PRIMARY.isActiveAndMatches(key) && (!RewardCallInClient.guiding() || RewardCallInClient.aiming())) {
                StreakNetwork.primary();
            }
        } else if (handleBonus(key) || resumeRover(key) || handleSlot(key)) {
            CLAIMED_KEYS.add(key);
            clearHotbarClicks(client, key);
        }
    }

    private static void clearHotbarClicks(Minecraft client, InputConstants.Key key) {
        // Forge posts the raw key event after vanilla queues the click.
        for (KeyMapping hotbar : client.options.keyHotbarSlots) {
            if (hotbar.getKey().equals(key)) clearClicks(hotbar);
        }
    }

    private static boolean stowForItemSwitch(Minecraft client, InputConstants.Key key) {
        if (client.options.keySwapOffhand.isActiveAndMatches(key)) return RewardCallInClient.stowGuide();
        for (var slot : client.options.keyHotbarSlots) {
            if (slot.isActiveAndMatches(key)) return RewardCallInClient.stowGuide();
        }
        return false;
    }

    private static boolean resumeRover(InputConstants.Key key) {
        if (!ROVER_RESUME.isActiveAndMatches(key)) return false;
        StreakClient.resumeRover();
        return true;
    }

    private static boolean handleBonus(InputConstants.Key key) {
        return CARE_BONUS.isActiveAndMatches(key) && StreakClient.handleBonus();
    }

    private static boolean handleSlot(InputConstants.Key key) {
        if (!REWARD_SLOTS.isActive()) return false;
        for (int i = 0; i < SLOTS.size(); i++) {
            if (SLOTS.get(i).isActiveAndMatches(key) && StreakClient.handleSlot(i)) return true;
        }
        return false;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void scroll(InputEvent.MouseScrollingEvent event) {
        if (Minecraft.getInstance().screen != null) return;
        if (event.getScrollDelta() != 0 && RewardCallInClient.stowGuide()) return;
        if (locked) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void blockInventoryKeys(TickEvent.ClientTickEvent event) {
        if (!locked || event.phase != TickEvent.Phase.START) return;
        var keys = Minecraft.getInstance().options;
        clearClicks(keys.keyInventory);
        clearClicks(keys.keyDrop);
        if (RewardCallInClient.guiding()) return;
        clearClicks(keys.keySwapOffhand);
        for (KeyMapping slot : keys.keyHotbarSlots) clearClicks(slot);
    }

    private static void clearClicks(KeyMapping key) {
        while (key.consumeClick()) { }
    }

    @Mod.EventBusSubscriber(modid = KillstreakMod.ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Registration {
        @SubscribeEvent public static void registerKeys(RegisterKeyMappingsEvent event) {
            SLOTS.forEach(event::register);
            event.register(PRIMARY);
            event.register(CANNON);
            event.register(GUIDE_AIM);
            event.register(ROVER_RESUME);
            event.register(CARE_CLAIM);
            event.register(CARE_BONUS);
            event.register(CARE_CANCEL);
        }
    }
}
