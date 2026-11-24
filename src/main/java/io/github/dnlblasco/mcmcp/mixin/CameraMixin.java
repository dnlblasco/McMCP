package io.github.dnlblasco.mcmcp.mixin;

import io.github.dnlblasco.mcmcp.game.ControlState;
import net.minecraft.client.Camera;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
abstract class CameraMixin {
    @Shadow
    public abstract Vec3 position();

    @Shadow
    protected abstract void setPosition(Vec3 position);

    @Inject(method = "alignWithEntity", at = @At("TAIL"))
    private void mcmcp$raise(float partialTicks, CallbackInfo ci) {
        double height = ControlState.cameraHeight;
        if (height != 0) setPosition(position().add(0, height, 0));
    }
}
