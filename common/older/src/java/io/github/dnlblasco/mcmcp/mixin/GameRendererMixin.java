package io.github.dnlblasco.mcmcp.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.dnlblasco.mcmcp.game.ControlState;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
    /** Keeps the game running when the window loses focus while it is being controlled. */
    @ModifyExpressionValue(
            method = "*",
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/Options;pauseOnLostFocus:Z"))
    private boolean mcmcp$pauseOnLostFocus(boolean original) {
        return original && !ControlState.isControlling();
    }
}
