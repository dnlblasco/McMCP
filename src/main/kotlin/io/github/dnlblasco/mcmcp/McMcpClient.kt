package io.github.dnlblasco.mcmcp

import io.github.dnlblasco.mcmcp.bridge.ClientBridge
import io.github.dnlblasco.mcmcp.game.ScreenCapture
import io.github.dnlblasco.mcmcp.game.Session
import io.github.dnlblasco.mcmcp.game.captureChat
import io.github.dnlblasco.mcmcp.game.captureLogs
import io.github.dnlblasco.mcmcp.game.runCommand
import io.github.dnlblasco.mcmcp.game.sendChatMessage
import io.github.dnlblasco.mcmcp.protocol.McpHandler
import io.github.dnlblasco.mcmcp.tools.ChatEntry
import io.github.dnlblasco.mcmcp.tools.ChatReadTool
import io.github.dnlblasco.mcmcp.tools.ChatSendTool
import io.github.dnlblasco.mcmcp.tools.CommandRunTool
import io.github.dnlblasco.mcmcp.tools.LogEntry
import io.github.dnlblasco.mcmcp.tools.LogsReadTool
import io.github.dnlblasco.mcmcp.tools.RingBuffer
import io.github.dnlblasco.mcmcp.tools.ScreenshotTool
import io.github.dnlblasco.mcmcp.tools.queryTools
import io.github.dnlblasco.mcmcp.tools.sessionTools
import io.github.dnlblasco.mcmcp.transport.McpHttpServer
import io.github.dnlblasco.mcmcp.transport.ServerConfig
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.Minecraft
import org.slf4j.LoggerFactory

object McMcpClient : ClientModInitializer {
    private const val MOD_ID = "mcmcp"
    private val logger = LoggerFactory.getLogger(MOD_ID)
    private val logs = RingBuffer<LogEntry>(5000)
    private val chat = RingBuffer<ChatEntry>(1000)
    private var server: McpHttpServer? = null

    override fun onInitializeClient() {
        captureLogs(logs)
        captureChat(chat)
        ClientLifecycleEvents.CLIENT_STARTED.register(::start)
        ClientLifecycleEvents.CLIENT_STOPPING.register { stop() }
    }

    private fun start(client: Minecraft) {
        // A broken MCP server should never take the game down with it.
        try {
            val loader = FabricLoader.getInstance()
            val config = ServerConfig.loadOrCreate(loader.configDir.resolve("$MOD_ID.json"))
            val bridge = ClientBridge(client::execute)
            val handler = McpHandler(
                serverVersion = loader.getModContainer(MOD_ID).get().metadata.version.friendlyString,
                tools = queryTools(client, bridge) + sessionTools(Session(client, bridge)) + listOf(
                    LogsReadTool(logs) { listOf(client.user.accessToken, config.token) },
                    ChatReadTool(chat),
                    ChatSendTool { message -> bridge.call { sendChatMessage(client, message) } },
                    CommandRunTool(chat, { command -> bridge.call { runCommand(client, command) } }),
                    ScreenshotTool(ScreenCapture(client, bridge)::capture),
                ),
                onToolFailure = { name, e -> logger.error("Tool {} failed", name, e) },
            )
            server = McpHttpServer(config.port, config.token.takeIf { config.requireToken }, handler::handle).also {
                it.start()
                logger.info("MCP server listening on http://127.0.0.1:{}/mcp", it.port)
            }
        } catch (e: Exception) {
            logger.error("Could not start the MCP server", e)
        }
    }

    private fun stop() {
        server?.let {
            it.stop()
            logger.info("MCP server stopped")
        }
        server = null
    }
}
