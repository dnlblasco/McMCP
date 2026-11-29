package io.github.dnlblasco.mcmcp.game

import io.github.dnlblasco.mcmcp.compat.Compat
import com.google.gson.JsonObject
import net.minecraft.SharedConstants
import net.minecraft.client.Minecraft

/** Snapshot of the high level client state. Must be called on the client thread. */
fun readGameStatus(client: Minecraft): JsonObject = JsonObject().apply {
    val server = client.currentServer
    addProperty(
        "state",
        when {
            client.level == null -> "menu"
            client.hasSingleplayerServer() -> "singleplayer"
            else -> "multiplayer"
        },
    )
    if (client.level != null && server != null) addProperty("server", server.ip)
    addProperty("screen", Compat.screen(client)?.javaClass?.simpleName)
    disconnectReason(Compat.screen(client))?.let { addProperty("disconnect_reason", it) }
    addProperty("overlay", Compat.overlay(client)?.javaClass?.simpleName)
    addProperty("window_focused", client.window.isFocused)
    addProperty("control_enabled", ControlState.enabled)
    addProperty("fps", client.fps)
    addProperty("version", SharedConstants.getCurrentVersion().name())
}
