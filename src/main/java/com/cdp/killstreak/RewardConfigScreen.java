package com.cdp.killstreak;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

final class RewardConfigScreen extends Screen {
    private static final int WIDTH = 386;
    private static final int PANEL_HEIGHT = 240;
    private static final int VISIBLE_FIELDS = 5;
    private static final int TEXT = 0xFFF2F6FA;
    private static final int MUTED = 0xFFADBCCB;
    private static final int ACCENT = 0xFF7CE0D2;
    private static final String TIER_RANGE = KillstreakConfig.TIERS.stream().map(String::valueOf).collect(Collectors.joining(" / "));
    private final Map<ResourceLocation, List<String>> drafts = new HashMap<>();
    private final Map<ResourceLocation, Boolean> enabledDrafts = new HashMap<>();
    private StreakNetwork.ConfigView view;
    private Component notice = Component.empty();
    private int selected;
    private int fieldScroll;
    private StreakNetwork.SaveConfig pendingSave;
    private int x;
    private int y;
    private int panelWidth;

    private RewardConfigScreen(StreakNetwork.ConfigView view) {
        super(label("title"));
        this.view = view;
    }

    static void receive(StreakNetwork.ConfigView next) {
        Minecraft client = Minecraft.getInstance();
        if (next.open()) client.setScreen(new RewardConfigScreen(next));
        else if (client.screen instanceof RewardConfigScreen screen) {
            var request = screen.pendingSave;
            screen.pendingSave = null;
            String status = next.status();
            if (request != null && "saved".equals(status)) {
                boolean confirmed = next.rewards().stream().anyMatch(reward -> reward.id().equals(request.reward())
                        && values(reward).equals(request.values()) && reward.enabled() == request.enabled());
                if (confirmed) {
                    screen.drafts.remove(request.reward());
                    screen.enabledDrafts.remove(request.reward());
                }
                else status = "stale";
            }
            if (!next.rewards().isEmpty()) {
                for (var latest : next.rewards()) {
                    var draft = screen.drafts.get(latest.id());
                    var previous = screen.view.rewards().stream().filter(reward -> reward.id().equals(latest.id())).findFirst().orElse(null);
                    if (previous != null && screen.enabledDrafts.getOrDefault(latest.id(), previous.enabled()) == previous.enabled()) {
                        screen.enabledDrafts.remove(latest.id());
                    }
                    if (draft == null || previous == null || draft.size() != latest.settings().size()) continue;
                    for (int i = 0; i < draft.size(); i++) {
                        if (draft.get(i).equals(format(previous.settings().get(i).value()))) {
                            draft.set(i, format(latest.settings().get(i).value()));
                        }
                    }
                }
                screen.view = next;
            }
            screen.notice = label(status);
            screen.rebuildWidgets();
        }
    }

    @Override protected void init() {
        panelWidth = Math.min(WIDTH, width - 18);
        x = (width - panelWidth) / 2;
        y = (height - PANEL_HEIGHT) / 2;
        if (current() != null) initSettings();
        addRenderableWidget(Button.builder(label("close"), button -> onClose())
                .bounds(x + panelWidth - 104, y + 210, 92, 20).build());
    }

    private StreakNetwork.RewardSettings current() {
        return view.rewards().isEmpty() ? null : view.rewards().get(Math.min(selected, view.rewards().size() - 1));
    }

    private List<String> draft(StreakNetwork.RewardSettings reward) {
        return drafts.computeIfAbsent(reward.id(), id -> new ArrayList<>(reward.settings().stream()
                .map(setting -> format(setting.value())).toList()));
    }

    private static List<Double> values(StreakNetwork.RewardSettings reward) {
        return reward.settings().stream().map(StreakNetwork.NumericSetting::value).toList();
    }

    private void initSettings() {
        StreakNetwork.RewardSettings reward = current();
        boolean enabled = enabledDrafts.getOrDefault(reward.id(), reward.enabled());
        addRenderableWidget(Button.builder(label(enabled ? "enabled" : "disabled"), button -> {
            enabledDrafts.put(reward.id(), !enabled);
            rebuildWidgets();
        }).bounds(x + panelWidth - 100, y + 8, 88, 18).build()).active = pendingSave == null;
        addRenderableWidget(Button.builder(rewardLabel(reward.id()), button -> {
            selected = (selected + 1) % view.rewards().size();
            fieldScroll = 0;
            notice = Component.empty();
            rebuildWidgets();
        }).bounds(x + 12, y + 34, panelWidth - 24, 20).build()).active = view.rewards().size() > 1 && pendingSave == null;

        fieldScroll = Math.min(fieldScroll, Math.max(0, reward.settings().size() - VISIBLE_FIELDS));
        var draft = draft(reward);
        for (int i = fieldScroll; i < Math.min(fieldScroll + VISIBLE_FIELDS, draft.size()); i++) {
            int index = i;
            var setting = reward.settings().get(i);
            int fieldY = y + 65 + 24 * (i - fieldScroll);
            if (setting.key().equals("kills")) {
                addRenderableWidget(Button.builder(Component.literal(draft.get(i)), button -> {
                    var tiers = KillstreakConfig.TIERS;
                    String value = tiers.get((tiers.indexOf(Integer.parseInt(draft.get(index))) + 1) % tiers.size()).toString();
                    draft.set(index, value);
                    button.setMessage(Component.literal(value));
                }).bounds(x + panelWidth - 100, fieldY, 88, 18).build()).active = pendingSave == null;
                continue;
            }
            var box = new EditBox(font, x + panelWidth - 100, fieldY, 88, 17,
                    label("field." + setting.key()));
            box.setMaxLength(Math.max(12, draft.get(i).length()));
            box.setFilter(value -> value.matches("[0-9]*\\.?[0-9]*"));
            box.setValue(draft.get(i));
            box.setResponder(value -> draft.set(index, value));
            box.setEditable(pendingSave == null);
            addRenderableWidget(box);
        }
        addRenderableWidget(Button.builder(label("save"), button -> save())
                .bounds(x + 12, y + 210, 92, 20).build()).active = pendingSave == null;
    }

    private void save() {
        var reward = current();
        List<Double> values = new ArrayList<>();
        var draft = draft(reward);
        for (int i = 0; i < draft.size(); i++) {
            var setting = reward.settings().get(i);
            double value;
            try { value = Double.parseDouble(draft.get(i)); }
            catch (NumberFormatException ignored) { value = Double.NaN; }
            if (!Double.isFinite(value) || value < setting.min() || value > setting.max()
                    || setting.integer() && value != Math.rint(value)) {
                notice = label("field_invalid", label("field." + setting.key()), format(setting.min()), format(setting.max()));
                return;
            }
            values.add(value);
        }
        pendingSave = new StreakNetwork.SaveConfig(reward.id(), values(reward), values, reward.enabled(),
                enabledDrafts.getOrDefault(reward.id(), reward.enabled()));
        notice = label("saving");
        rebuildWidgets();
        StreakNetwork.saveConfig(pendingSave);
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        var reward = current();
        if (pendingSave != null || reward == null || reward.settings().size() <= VISIBLE_FIELDS) return super.mouseScrolled(mouseX, mouseY, delta);
        fieldScroll = Math.max(0, Math.min(reward.settings().size() - VISIBLE_FIELDS, fieldScroll - (int) Math.signum(delta)));
        rebuildWidgets();
        return true;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        graphics.fill(x, y, x + panelWidth, y + PANEL_HEIGHT, 0xF316212C);
        graphics.fill(x, y, x + panelWidth, y + 2, ACCENT);
        graphics.drawString(font, title, x + 12, y + 12, TEXT);
        if (current() != null) {
            var fields = current().settings();
            for (int i = fieldScroll; i < Math.min(fieldScroll + VISIBLE_FIELDS, fields.size()); i++) {
                var field = fields.get(i);
                int row = y + 70 + 24 * (i - fieldScroll);
                graphics.drawString(font, label("field." + field.key()), x + 12, row, TEXT);
                String range = field.key().equals("kills") ? TIER_RANGE : format(field.min()) + "–" + format(field.max());
                graphics.drawString(font, range, x + panelWidth - 108 - font.width(range), row, MUTED);
            }
            if (fields.size() > VISIBLE_FIELDS) {
                int rail = x + panelWidth - 8, top = y + 65, railHeight = 111;
                int thumb = railHeight * VISIBLE_FIELDS / fields.size();
                int offset = (railHeight - thumb) * fieldScroll / (fields.size() - VISIBLE_FIELDS);
                graphics.fill(rail, top, rail + 3, top + railHeight, 0x996B7C83);
                graphics.fill(rail, top + offset, rail + 3, top + offset + thumb, ACCENT);
                graphics.drawString(font, label("scroll_fields"), x + panelWidth - 12 - font.width(label("scroll_fields")),
                        y + 187, MUTED);
            }
        }
        graphics.drawString(font, notice, x + 12, y + 187, ACCENT);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    static Component label(String key, Object... args) { return Component.translatable(RewardConfigTool.TEXT + key, args); }
    private static Component rewardLabel(ResourceLocation id) { return Component.translatable("reward." + id.getNamespace() + "." + id.getPath()); }
    private static String format(double number) { return BigDecimal.valueOf(number).stripTrailingZeros().toPlainString(); }
}
