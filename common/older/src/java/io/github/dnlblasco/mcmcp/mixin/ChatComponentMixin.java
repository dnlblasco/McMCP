package io.github.dnlblasco.mcmcp.mixin;

//#if MC >= 11901 && MC < 11903
//$$ @org.spongepowered.asm.mixin.Mixin(net.minecraft.client.gui.components.ChatComponent.class)
//$$ public abstract class ChatComponentMixin {
//$$     @org.spongepowered.asm.mixin.injection.Inject(
//$$         method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;ILnet/minecraft/client/GuiMessageTag;Z)V",
//$$         at = @org.spongepowered.asm.mixin.injection.At("HEAD"),
//$$         cancellable = true)
//$$     private void mcmcp$capture(net.minecraft.network.chat.Component message, net.minecraft.network.chat.MessageSignature signature, int time, net.minecraft.client.GuiMessageTag tag, boolean refresh, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
//$$         if (!refresh && !io.github.dnlblasco.mcmcp.compat.ChatHooks.message("chat", message)) ci.cancel();
//$$     }
//$$ }
//#elseif MC >= 11600 && MC < 11602
//$$ @org.spongepowered.asm.mixin.Mixin(net.minecraft.client.gui.components.ChatComponent.class)
//$$ public abstract class ChatComponentMixin {
//$$     @org.spongepowered.asm.mixin.injection.Inject(
//$$         method = "addMessage(Lnet/minecraft/network/chat/FormattedText;IIZ)V",
//$$         at = @org.spongepowered.asm.mixin.injection.At("HEAD"),
//$$         cancellable = true)
//$$     private void mcmcp$capture(net.minecraft.network.chat.FormattedText message, int id, int time, boolean refresh, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
//$$         if (!refresh && message instanceof net.minecraft.network.chat.Component && !io.github.dnlblasco.mcmcp.compat.ChatHooks.message("chat", (net.minecraft.network.chat.Component) message)) ci.cancel();
//$$     }
//$$ }
//#elseif MC < 11901
//$$ @org.spongepowered.asm.mixin.Mixin(net.minecraft.client.gui.components.ChatComponent.class)
//$$ public abstract class ChatComponentMixin {
//$$     @org.spongepowered.asm.mixin.injection.Inject(
//$$         method = "addMessage(Lnet/minecraft/network/chat/Component;IIZ)V",
//$$         at = @org.spongepowered.asm.mixin.injection.At("HEAD"),
//$$         cancellable = true)
//$$     private void mcmcp$capture(net.minecraft.network.chat.Component message, int id, int time, boolean refresh, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
//$$         if (!refresh && !io.github.dnlblasco.mcmcp.compat.ChatHooks.message("chat", message)) ci.cancel();
//$$     }
//$$ }
//#endif
