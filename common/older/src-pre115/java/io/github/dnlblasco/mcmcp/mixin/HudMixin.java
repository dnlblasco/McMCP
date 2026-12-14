package io.github.dnlblasco.mcmcp.mixin;

import io.github.dnlblasco.mcmcp.compat.HudHooks;
import net.minecraft.client.gui.Gui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
public abstract class HudMixin {
    @Inject(method = "render", at = @At("TAIL"))
    private void mcmcp$drawn(float partialTick, CallbackInfo ci) {
        HudHooks.drawn();
    }
}
