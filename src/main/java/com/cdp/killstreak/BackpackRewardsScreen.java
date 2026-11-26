package com.cdp.killstreak;

import com.cdp.codpattern.client.gui.CodTheme;
import com.cdp.codpattern.client.gui.refit.FlatColorButton;
import com.cdp.codpattern.client.gui.screen.WeaponMenuScreen;
import com.cdp.codpattern.config.backpack.BackpackClientCache;
import com.cdp.codpattern.config.backpack.BackpackConfig;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;

@Mod.EventBusSubscriber(modid = KillstreakMod.ID, value = Dist.CLIENT)
public final class BackpackRewardsScreen extends Screen {
    private static Map<String, StreakNetwork.Choice> rewardTiers = Map.of();
    private final Screen parent;
    private final int backpackId;
    private final BackpackConfig.Backpack backpack;
    private final int slot;
    private StreakNetwork.BackpackView view;
    private boolean pending;
    private int firstChoice;
    private int visibleChoices;
    private int totalChoices;

    private BackpackRewardsScreen(Screen parent, int backpackId, BackpackConfig.Backpack backpack, int slot, int column) {
        super(label("pick_title", column + 1));
        this.parent = parent;
        this.backpackId = backpackId;
        this.backpack = backpack;
        this.slot = slot;
    }

    @SubscribeEvent
    public static void addBackpackSlots(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof WeaponMenuScreen parent) || parent.getBAGSERIAL() == null) return;
        int unit = Math.max(1, parent.width / 120);
        var slots = orderedSlots(savedSlots(parent.getBackpack()));
        for (int i = 0; i < BackpackRewards.SLOT_COUNT; i++) {
            int column = i;
            int slot = slots.get(i).index();
            String id = slots.get(i).id();
            Component heading = unit >= 3 ? cardHeading(slots.get(i), column) : Component.literal(Integer.toString(column + 1));
            var card = new RewardCard(79 * unit + i * 12 * unit, parent.height - 18 * unit, 10 * unit, 12 * unit,
                    id, heading, slotName(id), null, false, false, button -> open(parent, parent.getBAGSERIAL(), parent.getBackpack(), slot, column));
            card.setTooltip(slotTooltip(column, id));
            event.addListener(card);
        }
    }

    public static List<Button> loadoutCards(Screen parent, BackpackConfig.PlayerBackpackData data,
                                            IntSupplier backpackId, boolean editing, int x, int y, int width) {
        int gap = 7;
        int available = width - gap * (BackpackRewards.SLOT_COUNT - 1);
        int height = Math.min(72, available / BackpackRewards.SLOT_COUNT);
        var order = new LoadoutOrder(() -> data.getBackpacks_MAP().get(backpackId.getAsInt()));
        List<Button> cards = new ArrayList<>(BackpackRewards.SLOT_COUNT);
        for (int i = 0; i < BackpackRewards.SLOT_COUNT; i++) {
            int column = i;
            int start = available * i / BackpackRewards.SLOT_COUNT;
            int end = available * (i + 1) / BackpackRewards.SLOT_COUNT;
            var card = new LoadoutCard(x + start + gap * i, y, end - start, height, editing,
                    column, () -> order.slotAt(column), button -> {
                        int id = backpackId.getAsInt();
                        var backpack = data.getBackpacks_MAP().get(id);
                        if (backpack != null) open(parent, id, backpack, order.slotAt(column).index(), column);
                    });
            cards.add(card);
        }
        return cards;
    }

    private static void open(Screen parent, int backpackId, BackpackConfig.Backpack backpack, int slot, int column) {
        Minecraft.getInstance().setScreen(new BackpackRewardsScreen(parent, backpackId, backpack, slot, column));
        StreakNetwork.requestBackpack(backpackId);
    }

    static void receive(StreakNetwork.BackpackView view) {
        receiveTiers(view.choices());
        var client = Minecraft.getInstance();
        if (!(client.screen instanceof BackpackRewardsScreen screen) || screen.backpackId != view.backpack()) return;
        screen.view = view;
        screen.pending = false;
        if (view.editable()) {
            ((BackpackRewardData) screen.backpack).killstreak$setSlots(view.slots());
            var cache = BackpackClientCache.get();
            if (cache != null && cache.getBackpacks_MAP().get(view.backpack()) instanceof BackpackRewardData cached) {
                cached.killstreak$setSlots(view.slots());
            }
        }
        if ("saved".equals(view.status())) client.setScreen(screen.parent);
        else screen.rebuildWidgets();
    }

    static void receiveTiers(List<StreakNetwork.Choice> choices) {
        rewardTiers = choices.stream().collect(Collectors.toUnmodifiableMap(StreakNetwork.Choice::id, choice -> choice));
        if (Minecraft.getInstance().screen instanceof BackpackRewardsScreen screen && screen.view != null && !screen.pending) {
            screen.rebuildWidgets();
        }
    }

    @Override protected void init() {
        int left = Math.max(8, width / 22);
        if (view != null && view.editable()) addChoices(left);
        addRenderableWidget(new TextCard(left, height - 23, 58, 18, label("back"), button -> onClose())).active = !pending;
    }

    private void addChoices(int left) {
        List<StreakNetwork.Choice> choices = new ArrayList<>();
        choices.add(new StreakNetwork.Choice("", 0, true));
        choices.addAll(rewardTiers.values().stream().filter(StreakNetwork.Choice::enabled)
                .sorted(Comparator.comparingInt(StreakNetwork.Choice::tier).thenComparing(StreakNetwork.Choice::id)).toList());
        int availableWidth = width - 2 * left - 28;
        visibleChoices = Math.max(1, Math.min(5, availableWidth / 94));
        totalChoices = choices.size();
        int cardWidth = Math.min(116, (availableWidth - (visibleChoices - 1) * 10) / visibleChoices);
        int cardHeight = Math.min(65, Math.max(42, height / 7));
        int row = height - cardHeight - 34;
        firstChoice = Math.min(firstChoice, Math.max(0, totalChoices - visibleChoices));
        for (int i = firstChoice; i < Math.min(firstChoice + visibleChoices, totalChoices); i++) {
            var choice = choices.get(i);
            boolean used = !choice.id().isEmpty() && tierUsed(choice.tier());
            Component name = choice.id().isEmpty() ? label("empty") : rewardName(choice.id());
            var card = new RewardCard(left + (i - firstChoice) * (cardWidth + 10), row, cardWidth, cardHeight,
                    choice.id(), null, name, choice.id().isEmpty() ? null : label("tier", choice.tier()),
                    choice.id().equals(view.slots().get(slot)), used, button -> save(choice.id()));
            card.active = !pending && !used;
            card.setTooltip(Tooltip.create(used ? label("tier_used") : name));
            addRenderableWidget(card);
        }
        if (totalChoices > visibleChoices) {
            addRenderableWidget(new TextCard(width - left - 18, row, 18, cardHeight / 2 - 1, Component.literal("›"),
                    button -> scroll(1))).active = !pending && firstChoice + visibleChoices < totalChoices;
            addRenderableWidget(new TextCard(width - left - 18, row + cardHeight / 2 + 1, 18, cardHeight / 2 - 1, Component.literal("‹"),
                    button -> scroll(-1))).active = !pending && firstChoice > 0;
        }
    }

    private boolean tierUsed(int tier) {
        for (int i = 0; i < BackpackRewards.SLOT_COUNT; i++) {
            if (i == slot) continue;
            String other = view.slots().get(i);
            var choice = rewardTiers.get(other);
            if (choice != null && choice.enabled() && choice.tier() == tier) return true;
        }
        return false;
    }

    private void save(String id) {
        String previous = view.slots().get(slot);
        if (previous.equals(id)) onClose();
        else {
            pending = true;
            StreakNetwork.saveBackpack(new StreakNetwork.BackpackSet(backpackId, slot, previous, id));
            rebuildWidgets();
        }
    }

    private void scroll(int direction) {
        firstChoice = Math.max(0, Math.min(firstChoice + direction, totalChoices - visibleChoices));
        rebuildWidgets();
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (pending || totalChoices <= visibleChoices) return super.mouseScrolled(mouseX, mouseY, delta);
        scroll(-(int) Math.signum(delta));
        return true;
    }

    @Override public void onClose() { if (!pending) minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        graphics.drawCenteredString(font, title, width / 2, Math.max(10, height / 20), CodTheme.TEXT_PRIMARY);
        if (view == null || pending || !view.status().isEmpty()) {
            String status = pending ? "saving" : view == null ? "loading" : view.status();
            graphics.drawCenteredString(font, label(status), width / 2, Math.max(24, height / 20 + 16), CodTheme.TEXT_SECONDARY);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private static final class RewardCard extends FlatColorButton {
        private final ResourceLocation icon;
        private final Component heading;
        private final Component tier;
        private final boolean equipped;
        private final boolean unavailable;

        RewardCard(int x, int y, int width, int height, String id, Component heading, Component name, Component tier,
                   boolean equipped, boolean unavailable, Button.OnPress press) {
            super(x, y, width, height, press);
            setMessage(name);
            icon = slotIcon(id);
            this.heading = heading;
            this.tier = tier;
            this.equipped = equipped;
            this.unavailable = unavailable;
        }

        @Override public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            super.renderWidget(graphics, mouseX, mouseY, partialTick);
            var font = Minecraft.getInstance().font;
            int x = getX(), y = getY(), center = x + width / 2;
            if (heading != null) graphics.drawCenteredString(font, heading, center, y - font.lineHeight - 3, CodTheme.TEXT_SECONDARY);
            if (tier != null) graphics.drawString(font, tier, x + 4, y + 4, unavailable ? 0xFFAAAAAA : 0xFFD5BB78, false);
            int size = Math.max(4, Math.min(34, Math.min(width - 6, height - 14)));
            int iconY = y + (height - size) / 2 - (heading == null ? 0 : 2);
            if (icon != null) {
                RenderSystem.enableBlend();
                graphics.setColor(1f, 1f, 1f, unavailable ? 0.4f : 1f);
                graphics.blit(icon, center - size / 2, iconY, size, size, 0, 0,
                        StreakClient.ICON_SIZE, StreakClient.ICON_SIZE, StreakClient.ICON_SIZE, StreakClient.ICON_SIZE);
                graphics.setColor(1f, 1f, 1f, 1f);
                RenderSystem.disableBlend();
            } else {
                int markY = y + height / 2 - 2;
                int arm = Math.min(6, Math.min(width, height) / 3);
                graphics.fill(center - arm, markY, center + arm + 1, markY + 1, 0xFF909896);
                if (heading != null) graphics.fill(center, markY - arm, center + 1, markY + arm + 1, 0xFF909896);
            }
            if (heading == null || height >= 36) {
                String name = font.plainSubstrByWidth(getMessage().getString(), Math.max(4, width - 4));
                graphics.drawCenteredString(font, name, center, y + height - font.lineHeight - 3,
                        unavailable ? 0xFF9A9A9A : CodTheme.TEXT_PRIMARY);
            }
            if (equipped || isHoveredOrFocused() && active) {
                graphics.renderOutline(x, y, width, height, equipped ? 0xFFD5BB78 : CodTheme.HOVER_BORDER);
            }
        }
    }

    private record LoadoutSlot(int index, String id, int tier) {}

    private static final class LoadoutOrder {
        private final Supplier<BackpackConfig.Backpack> backpack;
        private List<String> saved;
        private Map<String, StreakNetwork.Choice> tiers;
        private List<LoadoutSlot> slots;

        LoadoutOrder(Supplier<BackpackConfig.Backpack> backpack) { this.backpack = backpack; }

        LoadoutSlot slotAt(int column) {
            var current = savedSlots(backpack.get());
            if (tiers != rewardTiers || !Objects.equals(current, saved)) {
                saved = current;
                tiers = rewardTiers;
                slots = orderedSlots(current);
            }
            return slots.get(column);
        }
    }

    private static final class LoadoutCard extends FlatColorButton {
        private final int column;
        private final Supplier<LoadoutSlot> reward;
        private ResourceLocation icon;
        private Component heading;
        private LoadoutSlot displayedSlot;

        LoadoutCard(int x, int y, int width, int height, boolean editing, int column, Supplier<LoadoutSlot> reward, Button.OnPress press) {
            super(x, y, width, height, press);
            this.column = column;
            this.reward = reward;
            active = editing;
            refreshReward();
        }

        private void refreshReward() {
            var slot = reward.get();
            if (slot.equals(displayedSlot)) return;
            displayedSlot = slot;
            String id = slot.id();
            heading = cardHeading(slot, column);
            icon = slotIcon(id);
            setMessage(slotName(id));
            if (active) setTooltip(slotTooltip(column, id));
        }

        @Override public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            refreshReward();
            int x = getX(), y = getY();
            int center = x + width / 2, middle = y + height / 2;
            boolean highlighted = active && isHoveredOrFocused();
            graphics.fill(x, y, x + width, y + height, highlighted ? 0xE9304549 : 0xD51A272B);
            graphics.fill(x, y, x + 2, y + height, highlighted ? 0xFF74CEC4 : 0xAA4A827F);
            if (highlighted) graphics.renderOutline(x, y, width, height, 0xFF6B9A95);
            var font = Minecraft.getInstance().font;
            graphics.drawString(font, heading, x + 6, y + 5, 0xFFC6DDDA, false);
            if (icon != null) {
                int size = Math.min(width - 12, height - 28);
                RenderSystem.enableBlend();
                graphics.blit(icon, center - size / 2, middle - size / 2, size, size, 0, 0,
                        StreakClient.ICON_SIZE, StreakClient.ICON_SIZE, StreakClient.ICON_SIZE, StreakClient.ICON_SIZE);
                RenderSystem.disableBlend();
            } else {
                graphics.fill(center - 5, middle, center + 6, middle + 1, 0xFFA5BFBB);
                if (active) graphics.fill(center, middle - 5, center + 1, middle + 6, 0xFFA5BFBB);
            }
            String name = font.plainSubstrByWidth(getMessage().getString(), width - 12);
            graphics.drawString(font, name, x + 6, y + height - font.lineHeight - 4, 0xFFE3EBE9, false);
        }
    }

    private static final class TextCard extends FlatColorButton {
        TextCard(int x, int y, int width, int height, Component text, Button.OnPress press) {
            super(x, y, width, height, press);
            setMessage(text);
        }

        @Override public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            super.renderWidget(graphics, mouseX, mouseY, partialTick);
            graphics.drawCenteredString(Minecraft.getInstance().font, getMessage(), getX() + width / 2, getY() + (height - 8) / 2,
                    active ? CodTheme.TEXT_PRIMARY : CodTheme.TEXT_SECONDARY);
        }
    }

    private static Component rewardName(String id) { return Component.translatable("reward." + id.replace(':', '.')); }
    private static List<String> savedSlots(BackpackConfig.Backpack backpack) {
        return backpack == null ? null : ((BackpackRewardData) backpack).killstreak$getSlots();
    }

    private static List<LoadoutSlot> orderedSlots(List<String> saved) {
        List<LoadoutSlot> slots = new ArrayList<>(BackpackRewards.SLOT_COUNT);
        for (int i = 0; i < BackpackRewards.SLOT_COUNT; i++) {
            String id = saved != null && i < saved.size() && saved.get(i) != null ? saved.get(i) : "";
            var choice = rewardTiers.get(id);
            slots.add(new LoadoutSlot(i, id, choice == null || !choice.enabled() ? 0 : choice.tier()));
        }
        slots.sort(Comparator.comparingInt(slot -> slot.tier() > 0 ? slot.tier() : Integer.MAX_VALUE));
        return slots;
    }

    private static Component cardHeading(LoadoutSlot slot, int column) {
        return slot.tier() > 0 ? label("tier", slot.tier()) : label("card", column + 1);
    }
    private static Component slotName(String id) {
        if (id.isEmpty()) return label("empty");
        var choice = rewardTiers.get(id);
        return choice != null && !choice.enabled() ? label("disabled_reward", rewardName(id)) : rewardName(id);
    }
    private static ResourceLocation slotIcon(String id) {
        ResourceLocation reward = id.isEmpty() ? null : ResourceLocation.tryParse(id);
        return reward == null ? null : StreakClient.rewardIcon(reward);
    }

    private static Tooltip slotTooltip(int column, String id) {
        return Tooltip.create(label("slot_key", column + 1, ClientRewardInput.SLOTS.get(column).getTranslatedKeyMessage())
                .copy().append(" · ").append(slotName(id)));
    }

    private static Component label(String name, Object... args) { return Component.translatable("screen.cdp_killstreak.backpack." + name, args); }
}
