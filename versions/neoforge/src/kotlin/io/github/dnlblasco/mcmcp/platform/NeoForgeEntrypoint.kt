package io.github.dnlblasco.mcmcp.platform

import io.github.dnlblasco.mcmcp.McMcpClient
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.IEventBus
import net.neoforged.fml.common.Mod
//#if MC < 12005
//$$ import net.neoforged.fml.loading.FMLEnvironment
//#endif

//#if MC >= 12005
@Mod("mcmcp", dist = [Dist.CLIENT])
//#else
//$$ @Mod("mcmcp")
//#endif
class NeoForgeEntrypoint(modBus: IEventBus) {
    init {
        //#if MC >= 12005
        start(modBus)
        //#else
        //$$ if (FMLEnvironment.dist == Dist.CLIENT) start(modBus)
        //#endif
    }

    private fun start(modBus: IEventBus) {
        Platform.modBus = modBus
        McMcpClient.initialize()
    }
}
