package com.cdp.killstreak.mixin;

import com.cdp.codpattern.client.gui.screen.BackpackMenuScreen;
import com.cdp.codpattern.config.backpack.BackpackConfig;
import com.cdp.killstreak.BackpackRewardsScreen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Group;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.EnumMap;
import java.util.List;

@Mixin(value = BackpackMenuScreen.class, remap = false)
abstract class BackpackEditorMixin extends Screen {
    @Shadow private boolean editing;
    @Shadow private int bagId;
    @Shadow private BackpackConfig.PlayerBackpackData data;
    @Shadow @Final private EnumMap<?, Button> slotButtons;
    @Unique private static final int killstreak$REWARD_ROW_GAP = 7;
    @Unique private List<Button> killstreak$rewardCards = List.of();
    @Unique private Button killstreak$equipmentAnchor;

    protected BackpackEditorMixin(Component title) {
        super(title);
    }

    @Group(name = "killstreak$addSlots", min = 1, max = 1)
    @Inject(method = "addSlots(I)V", at = @At("TAIL"), require = 0)
    private void killstreak$addLegacyRewardSlots(int gutter, CallbackInfo ci) {
        killstreak$addRewardSlots(2 * gutter + 1);
    }

    @Group(name = "killstreak$addSlots", min = 1, max = 1)
    @Inject(method = "addSlots()I", at = @At("TAIL"), cancellable = true, require = 0)
    private void killstreak$addCanvasRewardSlots(CallbackInfoReturnable<Integer> result) {
        killstreak$addRewardSlots(killstreak$REWARD_ROW_GAP);
        if (!killstreak$rewardCards.isEmpty()) {
            Button first = killstreak$rewardCards.get(0);
            result.setReturnValue(Math.max(result.getReturnValueI(), first.getY() + first.getHeight()));
        }
    }

    @Inject(method = "positionColumns(III)V", at = @At("RETURN"), require = 0)
    private void killstreak$moveRewardSlots(int width, int top, int rowHeight, CallbackInfo ci) {
        if (killstreak$rewardCards.isEmpty()) return;
        Button first = killstreak$rewardCards.get(0);
        int dx = killstreak$equipmentAnchor.getX() - first.getX();
        int dy = killstreak$equipmentAnchor.getY() + killstreak$equipmentAnchor.getHeight() + killstreak$REWARD_ROW_GAP - first.getY();
        for (Button card : killstreak$rewardCards) card.setPosition(card.getX() + dx, card.getY() + dy);
    }

    @Unique
    private void killstreak$addRewardSlots(int gap) {
        killstreak$rewardCards = List.of();
        Button firstItem = null;
        Button secondItem = null;
        for (var entry : slotButtons.entrySet()) {
            switch (entry.getKey().name()) {
                case "ITEM1" -> firstItem = entry.getValue();
                case "ITEM2" -> secondItem = entry.getValue();
            }
        }
        if (firstItem == null || secondItem == null) return;
        killstreak$equipmentAnchor = firstItem;
        int x = firstItem.getX();
        int y = firstItem.getY() + firstItem.getHeight() + gap;
        int rowWidth = secondItem.getX() + secondItem.getWidth() - x;
        killstreak$rewardCards = BackpackRewardsScreen.loadoutCards(this, data, () -> bagId, editing, x, y, rowWidth);
        for (Button card : killstreak$rewardCards) addRenderableWidget(card);
    }
}
