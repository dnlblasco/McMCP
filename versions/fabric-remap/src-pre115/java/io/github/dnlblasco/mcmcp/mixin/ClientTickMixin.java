package io.github.dnlblasco.mcmcp.mixin;

import io.github.dnlblasco.mcmcp.compat.ClientHooks;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class ClientTickMixin {
    @Inject(method = "tick", at = @At("HEAD"))
    private void mcmcp$tickStarted(CallbackInfo ci) {
        ClientHooks.tickStarted((Minecraft) (Object) this);
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void mcmcp$tickEnded(CallbackInfo ci) {
        ClientHooks.tickEnded((Minecraft) (Object) this);
    }

    @Inject(method = "destroy", at = @At("HEAD"))
    private void mcmcp$stopping(CallbackInfo ci) {
        ClientHooks.stopped();
    }
}
