package io.github.dnlblasco.mcmcp

import io.github.dnlblasco.mcmcp.bridge.ClientBridge
import io.github.dnlblasco.mcmcp.bridge.TaskScheduler
import io.github.dnlblasco.mcmcp.game.ControlState
import io.github.dnlblasco.mcmcp.game.InputController
import io.github.dnlblasco.mcmcp.game.Navigator
import io.github.dnlblasco.mcmcp.game.readTerrain
import io.github.dnlblasco.mcmcp.tools.MapTool
import io.github.dnlblasco.mcmcp.tools.GotoTool
import io.github.dnlblasco.mcmcp.game.registerPanicKey
import io.github.dnlblasco.mcmcp.protocol.ToolException
import io.github.dnlblasco.mcmcp.tools.inputTools
import io.github.dnlblasco.mcmcp.game.ScreenCapture
import io.github.dnlblasco.mcmcp.game.ScreenController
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
import io.github.dnlblasco.mcmcp.tools.Camera
import io.github.dnlblasco.mcmcp.tools.PanoramaTool
import io.github.dnlblasco.mcmcp.tools.RingBuffer
import io.github.dnlblasco.mcmcp.tools.ScreenshotTool
import io.github.dnlblasco.mcmcp.tools.queryTools
import io.github.dnlblasco.mcmcp.tools.screenTools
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
    private val scheduler = TaskScheduler()
    private var server: McpHttpServer? = null

    override fun onInitializeClient() {
        captureLogs(logs)
        captureChat(chat)
        registerPanicKey(scheduler)
        ClientLifecycleEvents.CLIENT_STARTED.register(::start)
        ClientLifecycleEvents.CLIENT_STOPPING.register { stop() }
    }

    private fun start(client: Minecraft) {
        // A broken MCP server should never take the game down with it.
        try {
            val loader = FabricLoader.getInstance()
            val config = ServerConfig.loadOrCreate(loader.configDir.resolve("$MOD_ID.json"))
            val bridge = ClientBridge(client::execute)
            val input = InputController(client, bridge, scheduler)
            val capture = ScreenCapture(client, bridge)
            val camera = object : Camera {
                override fun rotation() = input.rotation()
                override fun turn(yaw: Double, pitch: Double) {
                    input.look(yaw, pitch, relative = false)
                }

                override fun capture() = capture.capture(hideHud = true)
            }
            val handler = McpHandler(
                serverVersion = loader.getModContainer(MOD_ID).get().metadata.version.friendlyString,
                tools = queryTools(client, bridge) + sessionTools(Session(client, bridge)) +
                    inputTools(input) +
                    screenTools(ScreenController(client, bridge)) + listOf(
                    LogsReadTool(logs) { listOf(client.user.accessToken, config.token) },
                    ChatReadTool(chat),
                    ChatSendTool { message -> bridge.call { sendChatMessage(client, message) } },
                    CommandRunTool(chat, { command -> bridge.call { runCommand(client, command) } }),
                    ScreenshotTool(capture::capture),
                    PanoramaTool(camera),
                    MapTool { radius -> bridge.call { readTerrain(client, radius) } },
                    GotoTool(Navigator(client, bridge, scheduler)::goTo),
                ),
                onToolFailure = { name, e -> logger.error("Tool {} failed", name, e) },
                beforeControl = {
                    if (!ControlState.enabled) {
                        throw ToolException("The player disabled remote control with the panic key. Do not retry until they enable it again.")
                    }
                    ControlState.touch()
                },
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
