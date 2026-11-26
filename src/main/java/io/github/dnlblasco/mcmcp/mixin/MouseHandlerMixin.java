package io.github.dnlblasco.mcmcp.mixin;

import io.github.dnlblasco.mcmcp.game.ControlState;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
abstract class MouseHandlerMixin {
    /** The game grabs the mouse on a click or when a screen closes. While it is being controlled, it stays free. */
    @Inject(method = "grabMouse", at = @At("HEAD"), cancellable = true)
    private void mcmcp$keepMouseFree(CallbackInfo ci) {
        if (ControlState.isActive()) ci.cancel();
    }
}
