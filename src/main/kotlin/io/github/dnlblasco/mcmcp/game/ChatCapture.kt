package io.github.dnlblasco.mcmcp.game

import io.github.dnlblasco.mcmcp.tools.ChatEntry
import io.github.dnlblasco.mcmcp.tools.RingBuffer
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents

/** Copies every chat and system message shown to the player into [buffer]. */
fun captureChat(buffer: RingBuffer<ChatEntry>) {
    ClientReceiveMessageEvents.CHAT.register { message, _, sender, _, _ ->
        buffer.add(ChatEntry("chat", sender?.name, message.string))
    }
    ClientReceiveMessageEvents.GAME.register { message, overlay ->
        buffer.add(ChatEntry(if (overlay) "action_bar" else "system", null, message.string))
    }
}
