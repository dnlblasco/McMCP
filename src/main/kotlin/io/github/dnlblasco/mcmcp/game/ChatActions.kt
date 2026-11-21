package io.github.dnlblasco.mcmcp.game

import io.github.dnlblasco.mcmcp.protocol.ToolException
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientPacketListener

// All functions here must be called on the client thread.

private fun Minecraft.requireConnection(): ClientPacketListener =
    connection?.takeIf { level != null && player != null }
        ?: throw ToolException("No world is loaded. Use world_open or server_connect first.")

fun sendChatMessage(client: Minecraft, message: String) = client.requireConnection().sendChat(message)

fun runCommand(client: Minecraft, command: String) = client.requireConnection().sendCommand(command)
