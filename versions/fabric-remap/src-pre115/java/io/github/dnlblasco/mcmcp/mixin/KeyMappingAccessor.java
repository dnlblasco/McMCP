package io.github.dnlblasco.mcmcp.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.Map;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(KeyMapping.class)
public interface KeyMappingAccessor {
    @Accessor("key")
    InputConstants.Key mcmcp$key();

    @Accessor("CATEGORY_SORT_ORDER")
    static Map<String, Integer> mcmcp$categories() {
        throw new AssertionError();
    }
}
