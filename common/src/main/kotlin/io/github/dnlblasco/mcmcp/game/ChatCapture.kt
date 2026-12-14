package io.github.dnlblasco.mcmcp.game

import io.github.dnlblasco.mcmcp.platform.Platform
import io.github.dnlblasco.mcmcp.tools.ChatEntry
import io.github.dnlblasco.mcmcp.tools.RingBuffer

/** Copies every chat and system message shown to the player into [buffer]. */
fun captureChat(buffer: RingBuffer<ChatEntry>) {
    Platform.onMessage { kind, sender, text -> buffer.add(ChatEntry(kind, sender, text)) }
}
