package io.github.dnlblasco.mcmcp.game

// Before 1.11 an empty slot held null instead of an empty stack, and a few members had other names. These give the
// old classes the shape the rest of the game layer expects.
//#if MC < 11100
//$$ internal val net.minecraft.item.ItemStack?.isEmpty: Boolean get() = this == null || stackSize <= 0
//$$ internal val net.minecraft.item.ItemStack?.count: Int get() = this?.stackSize ?: 0
//$$ internal val net.minecraft.util.math.Vec3d.x: Double get() = xCoord
//$$ internal val net.minecraft.util.math.Vec3d.y: Double get() = yCoord
//$$ internal val net.minecraft.util.math.Vec3d.z: Double get() = zCoord
//$$ internal val net.minecraft.client.Minecraft.fontRenderer: net.minecraft.client.gui.FontRenderer get() = fontRendererObj
//#endif

//#if MC >= 11000
internal typealias GameMode = net.minecraft.world.GameType
//#else
//$$ internal typealias GameMode = net.minecraft.world.WorldSettings.GameType
//$$ internal val net.minecraft.client.Minecraft.player get() = thePlayer
//$$ internal val net.minecraft.client.Minecraft.world get() = theWorld
//$$ internal val net.minecraft.block.state.IBlockState.propertyKeys get() = propertyNames
//#endif
