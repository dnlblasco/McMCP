package io.github.dnlblasco.mcmcp.platform

import io.github.dnlblasco.mcmcp.McMcpClient
import net.minecraftforge.api.distmarker.Dist
import net.minecraftforge.fml.common.Mod
import net.minecraftforge.fml.loading.FMLEnvironment

@Mod("mcmcp")
class ForgeEntrypoint {
    init {
        if (FMLEnvironment.dist == Dist.CLIENT) {
            //#if MC < 12106
            //$$ Platform.modBus = net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().modEventBus
            //#endif
            //#if MC < 11502
            //$$ NoMixinHooks.install()
            //#endif
            McMcpClient.initialize()
        }
    }
}
