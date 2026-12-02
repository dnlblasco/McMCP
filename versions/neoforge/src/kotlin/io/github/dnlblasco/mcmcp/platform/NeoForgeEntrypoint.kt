package io.github.dnlblasco.mcmcp.platform

import io.github.dnlblasco.mcmcp.McMcpClient
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.IEventBus
import net.neoforged.fml.common.Mod

@Mod("mcmcp", dist = [Dist.CLIENT])
class NeoForgeEntrypoint(modBus: IEventBus) {
    init {
        Platform.modBus = modBus
        McMcpClient.initialize()
    }
}
