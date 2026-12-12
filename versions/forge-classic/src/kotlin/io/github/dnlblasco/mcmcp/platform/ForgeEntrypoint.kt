package io.github.dnlblasco.mcmcp.platform

import io.github.dnlblasco.mcmcp.McMcpClient
import net.minecraftforge.fml.common.Mod
import net.minecraftforge.fml.common.event.FMLInitializationEvent

@Mod(modid = "mcmcp", name = "McMCP", clientSideOnly = true, acceptableRemoteVersions = "*")
class ForgeEntrypoint {
    @Mod.EventHandler
    fun init(@Suppress("UNUSED_PARAMETER") event: FMLInitializationEvent) {
        McMcpClient.initialize()
    }
}
