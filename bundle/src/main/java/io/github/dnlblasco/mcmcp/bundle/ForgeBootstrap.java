package io.github.dnlblasco.mcmcp.bundle;

import net.minecraftforge.fml.common.Mod;

/** The mod class that Forge, and NeoForge for 1.20.1, see. It hands over to the build for the running game. */
@Mod("mcmcp")
public final class ForgeBootstrap {
    public ForgeBootstrap() throws ReflectiveOperationException {
        Class.forName(Variants.PACKAGE + "." + Variants.current() + ".platform.ForgeEntrypoint")
                .getConstructor()
                .newInstance();
    }
}
