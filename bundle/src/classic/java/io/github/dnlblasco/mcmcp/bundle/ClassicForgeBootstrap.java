package io.github.dnlblasco.mcmcp.bundle;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;

/** The mod class that Forge for 1.8 to 1.12.2 sees. It hands over to the build for the running game. */
@Mod(modid = "mcmcp", name = "McMCP", clientSideOnly = true, acceptableRemoteVersions = "*")
public final class ClassicForgeBootstrap {
    @Mod.EventHandler
    public void init(FMLInitializationEvent event) throws ReflectiveOperationException {
        Class<?> entrypoint = Class.forName(Variants.PACKAGE + "." + Variants.current() + ".platform.ForgeEntrypoint");
        entrypoint.getMethod("init", FMLInitializationEvent.class).invoke(entrypoint.getConstructor().newInstance(), event);
    }
}
