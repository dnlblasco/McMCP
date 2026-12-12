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
//#endif

//#if MC < 10900
//$$ /** The kinds of slot click, in the order of the numbers the game used for them. */
//$$ enum class ClickType { PICKUP, QUICK_MOVE, SWAP, CLONE, THROW, QUICK_CRAFT, PICKUP_ALL }
//$$
//$$ internal val net.minecraft.client.Minecraft.connection get() = netHandler
//$$ internal val net.minecraft.world.WorldProvider.dimension: Int get() = dimensionId
//$$ internal val net.minecraft.block.state.IBlockState.isOpaqueCube: Boolean get() = block.isOpaqueCube
//$$ internal val net.minecraft.block.state.IBlockState.mapColor get() = block.getMapColor(this)
//$$ internal val net.minecraft.block.state.IBlockState.material get() = block.material
//$$ internal fun net.minecraft.block.state.IBlockState.getCollisionBoundingBox(world: net.minecraft.world.World, pos: net.minecraft.util.BlockPos) =
//$$     block.getCollisionBoundingBox(world, pos, this)
//$$ internal fun net.minecraft.world.chunk.IChunkProvider.getLoadedChunk(x: Int, z: Int): net.minecraft.world.chunk.Chunk? =
//$$     provideChunk(x, z)?.takeUnless { it is net.minecraft.world.chunk.EmptyChunk }
//#endif

// The first release of 1.8 has no generics in much of its API.
//#if MC < 10808
//$$ internal val net.minecraft.entity.Entity.name: String get() = commandSenderName
//$$ @Suppress("UNCHECKED_CAST")
//$$ internal val net.minecraft.block.state.IBlockState.propertyKeys: Collection<net.minecraft.block.properties.IProperty>
//$$     get() = propertyNames as Collection<net.minecraft.block.properties.IProperty>
//#endif

//#if MC >= 11000
//#elseif MC >= 10808
//$$ internal val net.minecraft.block.state.IBlockState.propertyKeys get() = propertyNames
//#endif
