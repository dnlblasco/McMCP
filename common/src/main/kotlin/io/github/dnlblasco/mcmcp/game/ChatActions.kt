package io.github.dnlblasco.mcmcp.game

import io.github.dnlblasco.mcmcp.protocol.ToolException
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientPacketListener

// All functions here must be called on the client thread.

private fun Minecraft.requireConnection(): ClientPacketListener =
    connection?.takeIf { level != null && player != null }
        ?: throw ToolException("No world is loaded. Use world_open or server_connect first.")

fun sendChatMessage(client: Minecraft, message: String) {
    val connection = client.requireConnection()
    //#if MC >= 11903
    connection.sendChat(message)
    //#elseif MC >= 11901
    //$$ client.player!!.chatSigned(message, null)
    //#else
    //$$ client.player!!.chat(message)
    //#endif
}

fun runCommand(client: Minecraft, command: String) {
    val connection = client.requireConnection()
    //#if MC >= 11903
    connection.sendCommand(command)
    //#elseif MC >= 11901
    //$$ client.player!!.commandSigned(command, null)
    //#elseif MC >= 11900
    //$$ client.player!!.command(command)
    //#else
    //$$ client.player!!.chat("/$command")
    //#endif
}
