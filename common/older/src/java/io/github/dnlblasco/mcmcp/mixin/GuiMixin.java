package io.github.dnlblasco.mcmcp.mixin;

//#if MC < 11903
//$$ @org.spongepowered.asm.mixin.Mixin(net.minecraft.client.gui.Gui.class)
//$$ public abstract class GuiMixin {
//$$     @org.spongepowered.asm.mixin.injection.Inject(
//$$         method = "setOverlayMessage(Lnet/minecraft/network/chat/Component;Z)V",
//$$         at = @org.spongepowered.asm.mixin.injection.At("HEAD"))
//$$     private void mcmcp$capture(net.minecraft.network.chat.Component message, boolean animate, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
//$$         io.github.dnlblasco.mcmcp.compat.ChatHooks.message("action_bar", message);
//$$     }
//$$ }
//#endif
