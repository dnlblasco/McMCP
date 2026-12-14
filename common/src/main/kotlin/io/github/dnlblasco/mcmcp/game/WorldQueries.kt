package io.github.dnlblasco.mcmcp.game

import io.github.dnlblasco.mcmcp.compat.Compat
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import io.github.dnlblasco.mcmcp.protocol.ToolException
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.entity.Entity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.HitResult
import kotlin.math.roundToLong

// All functions here must be called on the client thread.

private const val MAX_ENTITIES = 50

private fun Minecraft.requirePlayer(): LocalPlayer =
    player?.takeIf { level != null }
        ?: throw ToolException("No world is loaded. Join a singleplayer world or a server first.")

private fun Double.rounded() = (this * 100).roundToLong() / 100.0
private fun Float.rounded() = toDouble().rounded()

private fun JsonObject.addPosition(entity: Entity) = add("position", JsonObject().apply {
    addProperty("x", entity.x.rounded())
    addProperty("y", entity.y.rounded())
    addProperty("z", entity.z.rounded())
})

fun readPlayer(client: Minecraft): JsonObject {
    val player = client.requirePlayer()
    return JsonObject().apply {
        addProperty("name", player.name.string)
        addPosition(player)
        addProperty("yaw", player.yRot.rounded())
        addProperty("pitch", player.xRot.rounded())
        addProperty("on_ground", player.onGround())
        addProperty("dimension", player.level().dimension().identifier().toString())
        client.gameMode?.let { addProperty("game_mode", it.playerMode.name.lowercase()) }
        addProperty("health", player.health.rounded())
        addProperty("max_health", player.maxHealth.rounded())
        addProperty("armor", player.armorValue)
        addProperty("food", player.foodData.foodLevel)
        addProperty("saturation", player.foodData.saturationLevel.rounded())
        add("effects", JsonArray().apply {
            player.activeEffects.forEach { effect ->
                add(JsonObject().apply {
                    //#if MC >= 12005
                    addProperty("id", effect.effect.registeredName)
                    //#else
                    //$$ addProperty("id", BuiltInRegistries.MOB_EFFECT.getKey(effect.effect).toString())
                    //#endif
                    addProperty("level", effect.amplifier + 1)
                    //#if MC >= 11904
                    if (effect.isInfiniteDuration) addProperty("infinite", true)
                    else addProperty("seconds_left", effect.duration / 20)
                    //#else
                    //$$ addProperty("seconds_left", effect.duration / 20)
                    //#endif
                })
            }
        })
    }
}

internal fun describeStack(stack: ItemStack) = JsonObject().apply {
    addProperty("id", BuiltInRegistries.ITEM.getKey(stack.item).toString())
    addProperty("name", stack.hoverName.string)
    addProperty("count", stack.count)
    //#if MC >= 12005
    val components = stack.componentsPatch
    if (!components.isEmpty) addProperty("components", components.toString())
    //#else
    //$$ stack.tag?.takeUnless { it.isEmpty }?.let { addProperty("nbt", it.toString()) }
    //#endif
}

private fun slotKind(slot: Int) = when (slot) {
    in 0..8 -> "hotbar"
    in 9..35 -> "main"
    36 -> "feet"
    37 -> "legs"
    38 -> "chest"
    39 -> "head"
    40 -> "offhand"
    else -> "other"
}

fun readInventory(client: Minecraft): JsonObject {
    val inventory = client.requirePlayer().inventory
    return JsonObject().apply {
        addProperty("selected_slot", Compat.selectedSlot(inventory))
        add("slots", JsonArray().apply {
            for (slot in 0 until inventory.containerSize) {
                val stack = inventory.getItem(slot)
                if (stack.isEmpty) continue
                add(describeStack(stack).apply {
                    addProperty("slot", slot)
                    addProperty("kind", slotKind(slot))
                })
            }
        })
    }
}

private fun describeEntity(entity: Entity, player: LocalPlayer) = JsonObject().apply {
    addProperty("entity_id", entity.id)
    addProperty("type", BuiltInRegistries.ENTITY_TYPE.getKey(entity.type).toString())
    addProperty("name", entity.name.string)
    addPosition(entity)
    addProperty("distance", player.distanceTo(entity).rounded())
}

fun readSurroundings(client: Minecraft, radius: Int): JsonObject {
    val player = client.requirePlayer()
    val level = client.level!!
    return JsonObject().apply {
        add("target", JsonObject().apply {
            val hit = client.hitResult
            when {
                hit is EntityHitResult -> {
                    addProperty("kind", "entity")
                    add("entity", describeEntity(hit.entity, player))
                }
                hit is BlockHitResult && hit.type == HitResult.Type.BLOCK -> {
                    addProperty("kind", "block")
                    addProperty("id", BuiltInRegistries.BLOCK.getKey(level.getBlockState(hit.blockPos).block).toString())
                    addProperty("x", hit.blockPos.x)
                    addProperty("y", hit.blockPos.y)
                    addProperty("z", hit.blockPos.z)
                    addProperty("face", hit.direction.name.lowercase())
                    addProperty("distance", hit.location.distanceTo(player.eyePosition).rounded())
                }
                else -> addProperty("kind", "none")
            }
        })
        val nearby = level.entitiesForRendering()
            .filter { it !== player && player.distanceTo(it) <= radius }
            .sortedBy { player.distanceTo(it) }
        addProperty("entities_in_radius", nearby.size)
        add("entities", JsonArray().apply {
            nearby.take(MAX_ENTITIES).forEach { add(describeEntity(it, player)) }
        })
    }
}
