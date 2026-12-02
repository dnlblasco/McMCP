package io.github.dnlblasco.mcmcp.platform

import io.github.dnlblasco.mcmcp.McMcpClient
import net.fabricmc.api.ClientModInitializer

object FabricEntrypoint : ClientModInitializer {
    override fun onInitializeClient() = McMcpClient.initialize()
}
