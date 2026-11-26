package com.cdp.killstreak.mixin;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

import java.io.IOException;
import java.util.List;
import java.util.Set;

public final class OptionalMixins implements IMixinConfigPlugin {
    @Override public boolean shouldApplyMixin(String targetClass, String mixin) {
        if (mixin.equals("com.cdp.killstreak.mixin.TaczBulletAccess")) {
            try {
                MixinService.getService().getBytecodeProvider().getClassNode(targetClass);
                return true;
            } catch (ClassNotFoundException | IOException ignored) { return false; }
        }
        if (!mixin.equals("com.cdp.killstreak.mixin.BackpackEditorMixin")) return true;
        try {
            // The legacy release has a screen with the same name but a different editor.
            var screen = MixinService.getService().getBytecodeProvider().getClassNode(targetClass);
            return screen.superName.equals("com/cdp/codpattern/client/gui/screen/backpack/BackpackCanvasScreen")
                    && screen.methods.stream().anyMatch(method -> method.name.equals("addSlots")
                    && (method.desc.equals("(I)V") || method.desc.equals("()I")));
        } catch (ClassNotFoundException | IOException ignored) {
            return false;
        }
    }

    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return List.of(); }
    @Override public void preApply(String targetClass, ClassNode target, String mixin, IMixinInfo info) {}
    @Override public void postApply(String targetClass, ClassNode target, String mixin, IMixinInfo info) {}
}
