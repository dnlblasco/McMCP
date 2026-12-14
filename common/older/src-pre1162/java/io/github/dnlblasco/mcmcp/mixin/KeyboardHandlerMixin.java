package io.github.dnlblasco.mcmcp.mixin;

import io.github.dnlblasco.mcmcp.compat.ScreenHooks;
import net.minecraft.client.KeyboardHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerMixin {
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void mcmcp$keyPress(long window, int key, int scancode, int action, int modifiers, CallbackInfo ci) {
        if (action == 1 && ScreenHooks.pressed(key, scancode)) ci.cancel();
    }
}
