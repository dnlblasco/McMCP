package io.github.dnlblasco.mcmcp.game

import io.github.dnlblasco.mcmcp.tools.ChatEntry
import io.github.dnlblasco.mcmcp.tools.RingBuffer
//#if MC >= 11903
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
//#else
//$$ import io.github.dnlblasco.mcmcp.compat.ChatHooks
//#endif

/** Copies every chat and system message shown to the player into [buffer]. */
fun captureChat(buffer: RingBuffer<ChatEntry>) {
    //#if MC >= 11903
    ClientReceiveMessageEvents.CHAT.register { message, _, sender, _, _ ->
        buffer.add(ChatEntry("chat", sender?.name, message.string))
    }
    ClientReceiveMessageEvents.GAME.register { message, overlay ->
        buffer.add(ChatEntry(if (overlay) "action_bar" else "system", null, message.string))
    }
    //#else
    //$$ ChatHooks.onMessage { kind, text -> buffer.add(ChatEntry(kind, null, text)) }
    //#endif
}
