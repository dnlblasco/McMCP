package io.github.dnlblasco.mcmcp.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.dnlblasco.mcmcp.compat.ScreenHooks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Screen.class)
public abstract class ScreenMixin {
    @Shadow
    protected abstract <T extends AbstractWidget> T addButton(T widget);

    @Inject(method = "init(Lnet/minecraft/client/Minecraft;II)V", at = @At("TAIL"))
    private void mcmcp$initialized(Minecraft client, int width, int height, CallbackInfo ci) {
        ScreenHooks.initialized((Screen) (Object) this, this::addButton);
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void mcmcp$drawn(PoseStack pose, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        ScreenHooks.drawn(pose);
    }
}
