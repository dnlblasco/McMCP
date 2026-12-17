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
    // Forge before 1.17 and 1.20.2 to 1.20.4 run on SRG names, and its build leaves these shadows with the official ones,
    // so the SRG names are listed as aliases. They are the same on every version of each of those.
    @Shadow(aliases = {"func_216785_c", "m_90583_"})
    //#if MC >= 12106
    public abstract Vec3 position();
    //#else
    //$$ public abstract Vec3 getPosition();
    //#endif

    @Shadow(aliases = {"func_216774_a", "m_90581_"})
    protected abstract void setPosition(Vec3 position);

    @Shadow(aliases = {"func_216776_a", "m_90572_"})
    protected abstract void setRotation(float yaw, float pitch);

    @Inject(method = "alignWithEntity", at = @At("TAIL"))
    //#if MC >= 260100
    private void mcmcp$raise(float partialTicks, CallbackInfo ci) {
    //#else
    //$$ private void mcmcp$raise(CallbackInfo ci) {
    //#endif
        double[] pose = ControlState.cameraPose;
        if (pose != null) {
            setRotation((float) pose[3], (float) pose[4]);
            setPosition(new Vec3(pose[0], pose[1], pose[2]));
        }
        double height = ControlState.cameraHeight;
        //#if MC >= 12106
        if (height != 0) setPosition(position().add(0, height, 0));
        //#else
        //$$ if (height != 0) setPosition(getPosition().add(0, height, 0));
        //#endif
    }
}
