package io.github.dnlblasco.mcmcp.platform

import io.github.dnlblasco.mcmcp.McMcpClient
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.eventbus.api.SubscribeEvent
import net.minecraftforge.fml.common.Mod
import net.minecraftforge.fml.common.gameevent.TickEvent

@Mod("mcmcp")
class ForgeEntrypoint {
    init {
        MinecraftForge.EVENT_BUS.register(Starter())
    }

    /** Mods are constructed on a worker thread, so the mod starts with the first tick of the client. */
    class Starter {
        private var started = false

        @SubscribeEvent
        fun tick(@Suppress("UNUSED_PARAMETER") event: TickEvent.ClientTickEvent) {
            if (started) return
            started = true
            McMcpClient.initialize()
        }
    }
}
