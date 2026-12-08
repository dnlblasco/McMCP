package io.github.dnlblasco.mcmcp.game

import io.github.dnlblasco.mcmcp.compat.Compat
import io.github.dnlblasco.mcmcp.tools.SessionControl
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import io.github.dnlblasco.mcmcp.bridge.ClientBridge
import io.github.dnlblasco.mcmcp.protocol.ToolException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.ConnectScreen
import net.minecraft.client.gui.screens.DisconnectedScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.TitleScreen
import net.minecraft.client.multiplayer.ServerData
import net.minecraft.client.multiplayer.ServerData.ServerPackStatus
import net.minecraft.client.multiplayer.ServerList
import net.minecraft.client.multiplayer.resolver.ServerAddress
//#if MC >= 12100
import net.minecraft.network.DisconnectionDetails
//#else
//#endif
import net.minecraft.network.chat.Component

/** Text shown by a [DisconnectedScreen]: why a connection failed or ended. */
internal fun disconnectReason(screen: Screen?): String? {
    if (screen !is DisconnectedScreen) return null
    //#if MC >= 12100
    val field = Names.field(DisconnectedScreen::class.java, "details")
    return (field.get(screen) as DisconnectionDetails).reason().string
    //#else
    //$$ return (Names.field(DisconnectedScreen::class.java, "reason").get(screen) as Component).string
    //#endif
}

/**
 * Joins and leaves worlds and servers. These operations take many ticks, so every method starts the operation
 * on the client thread and then polls from the calling thread until it settles. None may be called from the
 * client thread.
 */
class Session(private val client: Minecraft, private val bridge: ClientBridge) : SessionControl {
    private class Snapshot(val inWorld: Boolean, val screen: Screen?)

    override fun servers(): JsonObject = bridge.call {
        val list = ServerList(client).apply { load() }
        JsonObject().apply {
            add("servers", JsonArray().apply {
                for (i in 0 until list.size()) {
                    val server = list.get(i)
                    add(JsonObject().apply {
                        addProperty("name", server.name)
                        addProperty("address", server.ip)
                    })
                }
            })
        }
    }

    override fun worlds(): JsonObject {
        //#if MC >= 11900
        val summaries = bridge.callAsync {
            client.levelSource.loadLevelSummaries(client.levelSource.findLevelCandidates())
        }
        //#else
        //$$ val summaries = bridge.call { client.levelSource.levelList }
        //#endif
        return JsonObject().apply {
            add("worlds", JsonArray().apply {
                summaries.sortedByDescending { it.lastPlayed }.forEach { world ->
                    add(JsonObject().apply {
                        addProperty("id", world.levelId)
                        addProperty("name", world.levelName)
                        addProperty("game_mode", world.gameMode.name.lowercase())
                        //#if MC >= 12005
                        addProperty("commands_allowed", world.hasCommands())
                        //#else
                        //$$ addProperty("commands_allowed", world.hasCheats())
                        //#endif
                        addProperty("last_played", Instant.ofEpochMilli(world.lastPlayed).toString())
                    })
                }
            })
        }
    }

    @Synchronized
    override fun openWorld(id: String, timeout: Duration): JsonObject {
        val known = worlds().getAsJsonArray("worlds").map { it.asJsonObject["id"].asString }
        if (id !in known) throw ToolException("There is no world with id '$id'. Call world_list to see the available ids.")

        val initial = bridge.call {
            requireNoWorld()
            TitleScreen().also { Compat.setScreen(client, it) }
        }
        // Not awaited: opening a world can keep the client thread busy for longer than the bridge timeout.
        //#if MC >= 12005
        client.execute { client.createWorldOpenFlows().openWorld(id) { Compat.setScreen(client, TitleScreen()) } }
        //#elseif MC >= 12003
        //$$ client.execute { client.createWorldOpenFlows().checkForBackupAndLoad(id) { Compat.setScreen(client, TitleScreen()) } }
        //#elseif MC >= 11900
        //$$ client.execute { client.createWorldOpenFlows().loadLevel(initial, id) }
        //#else
        //$$ client.execute { client.loadLevel(id) }
        //#endif

        awaitWorld(timeout, initial) { screen ->
            "The game is asking for confirmation before opening the world (${describe(screen)}). " +
                "The player has to answer it in the game window."
        }
        return bridge.call { readGameStatus(client) }
    }

    @Synchronized
    override fun connect(address: String, timeout: Duration, acceptResourcePacks: Boolean): JsonObject {
        if (!ServerAddress.isValidAddress(address)) {
            throw ToolException("'$address' is not a valid server address. Use host or host:port.")
        }
        val initial = bridge.call {
            requireNoWorld()
            //#if MC >= 12002
            val data = ServerData(address, address, ServerData.Type.OTHER)
            //#else
            //$$ val data = ServerData(address, address, false)
            //#endif
            //#if MC >= 11900
            ServerList(client).apply { load() }.get(address)?.let { data.copyFrom(it) }
            //#else
            //$$ val saved = ServerList(client).apply { load() }
            //$$ (0 until saved.size()).map(saved::get).find { it.ip == address }?.let { data.copyFrom(it) }
            //#endif
            data.setResourcePackStatus(if (acceptResourcePacks) ServerPackStatus.ENABLED else ServerPackStatus.DISABLED)
            val title = TitleScreen()
            Compat.setScreen(client, title)
            //#if MC >= 12005
            ConnectScreen.startConnecting(title, client, ServerAddress.parseString(address), data, false, null)
            //#elseif MC >= 12000
            //$$ ConnectScreen.startConnecting(title, client, ServerAddress.parseString(address), data, false)
            //#else
            //$$ ConnectScreen.startConnecting(title, client, ServerAddress.parseString(address), data)
            //#endif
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
            if (client.level == null) throw ToolException("Not connected to any server or world.")
        }
        client.execute { Compat.leaveWorld(client) }

        val deadline = System.nanoTime() + timeout.toNanos()
        while (System.nanoTime() < deadline) {
            if (snapshot()?.inWorld == false) return bridge.call { readGameStatus(client) }
            Thread.sleep(POLL_MS)
        }
        throw ToolException("Still leaving the world after ${timeout.seconds} s. It may be saving, check status in a moment.")
    }

    private fun requireNoWorld() {
        if (client.level != null) throw ToolException("Already in a world or server. Call server_disconnect first.")
    }

    /** Null while the client thread is too busy to answer, which is normal while loading. */
    private fun snapshot(): Snapshot? = try {
        bridge.call {
            val screen = Compat.screen(client)
            val loading = screen?.let { Names.simple(it.javaClass) } == "LevelLoadingScreen"
            Snapshot(client.level != null && client.player != null && !loading, screen)
        }
    } catch (e: ToolException) {
        null
    }

    private fun awaitWorld(timeout: Duration, initial: Screen, onPrompt: (Screen) -> String) {
        val deadline = System.nanoTime() + timeout.toNanos()
        var prompt: Screen? = null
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

    private fun describe(screen: Screen) =
        listOf(Names.simple(screen.javaClass), screen.title.string).filter { it.isNotBlank() }.joinToString(": ")

    private fun abortConnection() {
        if (client.level != null) {
            Compat.leaveWorld(client)
            return
        }
        val screen = Compat.screen(client)
        if (screen is ConnectScreen) {
            fun field(name: String) = Names.field(ConnectScreen::class.java, name)
            synchronized(screen) {
                field("aborted").setBoolean(screen, true)
                // Older versions keep no handle on the connection attempt.
                runCatching { (field("channelFuture").get(screen) as? io.netty.channel.ChannelFuture)?.cancel(true) }
                (field("connection").get(screen) as? net.minecraft.network.Connection)
                    ?.disconnect(Component.translatable("connect.aborted"))
            }
        } else {
            // A prompt during login or configuration still has a live connection behind it.
            client.connection?.connection?.disconnect(Component.translatable("connect.aborted"))
        }
        Compat.setScreen(client, TitleScreen())
    }

    private companion object {
        const val POLL_MS = 100L
        val PROMPT_GRACE_NANOS = TimeUnit.SECONDS.toNanos(3)
        val LOADING_SCREENS = setOf(
            "ConnectScreen", "LevelLoadingScreen", "GenericMessageScreen", "ProgressScreen",
            "GenericWaitingScreen", "ServerReconfigScreen", "FileFixerProgressScreen",
        )
    }
}
