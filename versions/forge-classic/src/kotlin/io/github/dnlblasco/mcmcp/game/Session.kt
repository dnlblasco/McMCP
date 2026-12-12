package io.github.dnlblasco.mcmcp.game

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import io.github.dnlblasco.mcmcp.bridge.ClientBridge
import io.github.dnlblasco.mcmcp.protocol.ToolException
import io.github.dnlblasco.mcmcp.tools.SessionControl
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiDisconnected
import net.minecraft.client.gui.GuiMainMenu
import net.minecraft.client.gui.GuiScreen
import net.minecraft.client.multiplayer.GuiConnecting
import net.minecraft.client.multiplayer.ServerData
import net.minecraft.client.multiplayer.ServerList
import net.minecraft.network.NetworkManager
import net.minecraft.util.text.ITextComponent
import net.minecraft.util.text.TextComponentTranslation
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit

/** Text shown by a disconnect screen: why a connection failed or ended. */
internal fun disconnectReason(screen: GuiScreen?): String? {
    if (screen !is GuiDisconnected) return null
    return (Reflect.field(GuiDisconnected::class.java, "message", "field_146304_f").get(screen) as ITextComponent).unformattedText
}

/**
 * Joins and leaves worlds and servers. These operations take many ticks, so every method starts the operation
 * on the client thread and then polls from the calling thread until it settles. None may be called from the
 * client thread.
 */
class Session(private val client: Minecraft, private val bridge: ClientBridge) : SessionControl {
    private class Snapshot(val inWorld: Boolean, val screen: GuiScreen?)

    override fun servers(): JsonObject = bridge.call {
        val list = ServerList(client).apply { loadServerList() }
        JsonObject().apply {
            add("servers", JsonArray().apply {
                for (i in 0 until list.countServers()) {
                    val server = list.getServerData(i)
                    add(JsonObject().apply {
                        addProperty("name", server.serverName)
                        addProperty("address", server.serverIP)
                    })
                }
            })
        }
    }

    override fun worlds(): JsonObject {
        val summaries = bridge.call { saves() }
        return JsonObject().apply {
            add("worlds", JsonArray().apply {
                summaries.sortedByDescending { it.lastTimePlayed }.forEach { world ->
                    add(JsonObject().apply {
                        addProperty("id", world.fileName)
                        addProperty("name", world.displayName)
                        addProperty("game_mode", world.enumGameType.name.lowercase())
                        addProperty("commands_allowed", world.cheatsEnabled)
                        addProperty("last_played", Instant.ofEpochMilli(world.lastTimePlayed).toString())
                    })
                }
            })
        }
    }

//#if MC >= 10808
    private fun saves() = client.saveLoader.saveList
//#else
//$$     @Suppress("UNCHECKED_CAST")
//$$     private fun saves() = client.saveLoader.saveList as List<net.minecraft.world.storage.SaveFormatComparator>
//#endif

    @Synchronized
    override fun openWorld(id: String, timeout: Duration): JsonObject {
        val known = worlds().getAsJsonArray("worlds").map { it.asJsonObject["id"].asString }
        if (id !in known) throw ToolException("There is no world with id '$id'. Call world_list to see the available ids.")
        val initial = bridge.call {
            requireNoWorld()
            GuiMainMenu().also { Compat.setScreen(client, it) }
        }
        // Not awaited: opening a world can keep the client thread busy for longer than the bridge timeout.
        Compat.execute(client) {
            val summary = saves().find { it.fileName == id }
            client.launchIntegratedServer(id, summary?.displayName ?: id, null)
        }
        awaitWorld(timeout, initial) { screen ->
            "The game is asking for confirmation before opening the world (${describe(screen)}). " +
                "The player has to answer it in the game window."
        }
        return bridge.call { readGameStatus(client) }
    }

    @Synchronized
    override fun connect(address: String, timeout: Duration, acceptResourcePacks: Boolean): JsonObject {
        if (address.isBlank()) throw ToolException("'$address' is not a valid server address. Use host or host:port.")
        val initial = bridge.call {
            requireNoWorld()
//#if MC >= 10808
            val data = ServerData(address, address, false)
//#else
//$$             val data = ServerData(address, address)
//#endif
            val saved = ServerList(client).apply { loadServerList() }
            (0 until saved.countServers()).map(saved::getServerData).find { it.serverIP == address }?.let { data.copyFrom(it) }
            data.resourceMode = if (acceptResourcePacks) ServerData.ServerResourceMode.ENABLED else ServerData.ServerResourceMode.DISABLED
            val title = GuiMainMenu()
            Compat.setScreen(client, title)
            Compat.setScreen(client, GuiConnecting(title, client, data))
            title
        }
        try {
            awaitWorld(timeout, initial) { screen ->
                "The connection is blocked by a prompt (${describe(screen)}) and was cancelled. If the server " +
                    "requires a resource pack, retry with resource_packs=accept only if the user trusts this server."
            }
        } catch (e: ToolException) {
            bridge.call { abortConnection() }
            throw e
        }
        return bridge.call { readGameStatus(client) }
    }

    @Synchronized
    override fun disconnect(timeout: Duration): JsonObject {
        bridge.call {
            if (client.world == null) throw ToolException("Not connected to any server or world.")
        }
        Compat.execute(client) { leaveWorld() }
        val deadline = System.nanoTime() + timeout.toNanos()
        while (System.nanoTime() < deadline) {
            if (snapshot()?.inWorld == false) return bridge.call { readGameStatus(client) }
            Thread.sleep(POLL_MS)
        }
        throw ToolException("Still leaving the world after ${timeout.seconds} s. It may be saving, check status in a moment.")
    }

    private fun leaveWorld() {
        // Not in singleplayer: loadWorld waits for the integrated server to remove the player, and it waits forever
        // if the server has already seen them log out and stopped.
        if (!client.isIntegratedServerRunning) client.world?.sendQuittingDisconnectingPacket()
        client.loadWorld(null)
        Compat.setScreen(client, GuiMainMenu())
    }

    private fun requireNoWorld() {
        if (client.world != null) throw ToolException("Already in a world or server. Call server_disconnect first.")
    }

    /** Null while the client thread is too busy to answer, which is normal while loading. */
    private fun snapshot(): Snapshot? = try {
        bridge.call {
            val screen = Compat.screen(client)
            val loading = screen?.let { Names.simple(it.javaClass) } == "LevelLoadingScreen"
            Snapshot(client.world != null && client.player != null && !loading, screen)
        }
    } catch (e: ToolException) {
        null
    }

    private fun awaitWorld(timeout: Duration, initial: GuiScreen, onPrompt: (GuiScreen) -> String) {
        val deadline = System.nanoTime() + timeout.toNanos()
        var prompt: GuiScreen? = null
        var promptSince = 0L
        while (System.nanoTime() < deadline) {
            val state = snapshot()
            if (state != null) {
                if (state.inWorld) return
                disconnectReason(state.screen)?.let { throw ToolException("Could not join: $it") }
                val screen = state.screen
                if (screen == null || screen === initial || Names.simple(screen.javaClass) in LOADING_SCREENS) {
                    prompt = null
                } else if (screen !== prompt) {
                    prompt = screen
                    promptSince = System.nanoTime()
                } else if (System.nanoTime() - promptSince > PROMPT_GRACE_NANOS) {
                    throw ToolException(onPrompt(screen))
                }
            }
            Thread.sleep(POLL_MS)
        }
        throw ToolException("Timed out after ${timeout.seconds} s without joining.")
    }

    private fun describe(screen: GuiScreen) = Names.simple(screen.javaClass)

    private fun abortConnection() {
        if (client.world != null) {
            leaveWorld()
            return
        }
        val screen = Compat.screen(client)
        if (screen is GuiConnecting) {
            synchronized(screen) {
                Reflect.field(GuiConnecting::class.java, "cancel", "field_146373_h").setBoolean(screen, true)
                (Reflect.field(GuiConnecting::class.java, "networkManager", "field_146371_g").get(screen) as? NetworkManager)
                    ?.closeChannel(TextComponentTranslation("connect.aborted"))
            }
        } else {
            client.connection?.networkManager?.closeChannel(TextComponentTranslation("connect.aborted"))
        }
        Compat.setScreen(client, GuiMainMenu())
    }

    private companion object {
        const val POLL_MS = 100L
        val PROMPT_GRACE_NANOS = TimeUnit.SECONDS.toNanos(3)
        val LOADING_SCREENS = setOf("ConnectScreen", "LevelLoadingScreen", "ProgressScreen")
    }
}
