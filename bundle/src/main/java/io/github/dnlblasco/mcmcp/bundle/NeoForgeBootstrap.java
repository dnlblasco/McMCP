package io.github.dnlblasco.mcmcp.bundle;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

/** The mod class that NeoForge 20.2 and newer see. It hands over to the build for the running game. */
@Mod("mcmcp")
public final class NeoForgeBootstrap {
    public NeoForgeBootstrap(IEventBus modBus) throws ReflectiveOperationException {
        if (NeoForgeBootstrap.class.getClassLoader().getResource("net/minecraft/client/Minecraft.class") == null) return;
        Class.forName(Variants.PACKAGE + "." + Variants.current() + ".platform.NeoForgeEntrypoint")
                .getConstructor(IEventBus.class)
                .newInstance(modBus);
    }
}
