package io.github.dnlblasco.mcmcp.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.dnlblasco.mcmcp.game.ControlState;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    //#if MC >= 260100
    /** Keeps the game running when the window loses focus while it is being controlled. */
    @ModifyExpressionValue(
            method = "*",
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/Options;pauseOnLostFocus:Z"))
    private boolean mcmcp$pauseOnLostFocus(boolean original) {
        return original && !ControlState.isControlling();
    }
    //#endif

    /** A held attack only continues while the mouse is grabbed, which never happens in the background. */
    @ModifyExpressionValue(
            method = "handleKeybinds",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/MouseHandler;isMouseGrabbed()Z"))
    private boolean mcmcp$isMouseGrabbed(boolean original) {
        return original || ControlState.isHoldingAttack();
    }
}
