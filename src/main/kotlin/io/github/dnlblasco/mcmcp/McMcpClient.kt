package io.github.dnlblasco.mcmcp

import io.github.dnlblasco.mcmcp.bridge.ClientBridge
import io.github.dnlblasco.mcmcp.bridge.TaskScheduler
import io.github.dnlblasco.mcmcp.game.ControlState
import io.github.dnlblasco.mcmcp.game.InputController
import io.github.dnlblasco.mcmcp.game.Navigator
import io.github.dnlblasco.mcmcp.game.SettingsController
import io.github.dnlblasco.mcmcp.tools.settingsTools
import io.github.dnlblasco.mcmcp.game.OffscreenCamera
import io.github.dnlblasco.mcmcp.game.readTerrain
import io.github.dnlblasco.mcmcp.tools.MapTool
import io.github.dnlblasco.mcmcp.tools.GotoTool
import io.github.dnlblasco.mcmcp.game.registerPanicKey
import io.github.dnlblasco.mcmcp.game.registerControlIndicator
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
import io.github.dnlblasco.mcmcp.tools.PanoramaTool
import io.github.dnlblasco.mcmcp.tools.RingBuffer
import io.github.dnlblasco.mcmcp.tools.ScreenshotTool
import io.github.dnlblasco.mcmcp.tools.queryTools
import io.github.dnlblasco.mcmcp.tools.screenTools
import io.github.dnlblasco.mcmcp.tools.sessionTools
import io.github.dnlblasco.mcmcp.transport.McpHttpServer
import io.github.dnlblasco.mcmcp.transport.ServerConfig
import io.github.dnlblasco.mcmcp.game.ConfigAccess
import io.github.dnlblasco.mcmcp.game.registerConfigButton
import io.github.dnlblasco.mcmcp.protocol.Permissions
import io.github.dnlblasco.mcmcp.script.ScriptRunner
import io.github.dnlblasco.mcmcp.script.ScriptStore
import io.github.dnlblasco.mcmcp.tools.scriptTools
import io.github.dnlblasco.mcmcp.tools.buildTools
import io.github.dnlblasco.mcmcp.builder.BuildSession
import io.github.dnlblasco.mcmcp.game.MinecraftBuildWorld
import io.github.dnlblasco.mcmcp.game.BuildCamera
import io.github.dnlblasco.mcmcp.builder.Schematics
import io.github.dnlblasco.mcmcp.tools.buildViewTools
import net.minecraft.SharedConstants
import com.google.gson.JsonObject
import java.io.IOException
import java.nio.file.Path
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
    private var access: ConfigAccess? = null

    /** Exposed for the in-game tests. */
    @Volatile
    var buildWorld: MinecraftBuildWorld? = null
        private set

    @Volatile
    private var config = ServerConfig(ServerConfig.DEFAULT_PORT, false, "")

    @Volatile
    private var permissions = Permissions()

    override fun onInitializeClient() {
        captureLogs(logs)
        captureChat(chat)
        registerControlIndicator(registerPanicKey(scheduler))
        registerConfigButton { access }
        ClientLifecycleEvents.CLIENT_STARTED.register(::start)
        ClientLifecycleEvents.CLIENT_STOPPING.register { stop() }
    }

    private fun start(client: Minecraft) {
        // A broken MCP server should never take the game down with it.
        try {
            val loader = FabricLoader.getInstance()
            val path = loader.configDir.resolve("$MOD_ID.toml")
            use(ServerConfig.loadOrCreate(path))
            val bridge = ClientBridge(client::execute)
            val input = InputController(client, bridge, scheduler)
            val capture = ScreenCapture(client, bridge)
            lateinit var handler: McpHandler
            val buildWorld = MinecraftBuildWorld(client, bridge)
            this.buildWorld = buildWorld
            val builds = BuildSession(buildWorld)
            val schematics = Schematics(loader.configDir.resolve(MOD_ID).resolve("schematics")) {
                SharedConstants.getCurrentVersion().dataVersion().version()
            }
            val scripts = ScriptRunner(
                callTool = { name, arguments -> handler.call(name, arguments) },
                stopReason = {
                    if (ControlState.enabled) permissions.denial("script_run") else "Cancelled: the player pressed the panic key."
                },
                onAbort = { handler.call("release_all", JsonObject()) },
            )
            handler = McpHandler(
                serverVersion = loader.getModContainer(MOD_ID).get().metadata.version.friendlyString,
                tools = queryTools(client, bridge) + sessionTools(Session(client, bridge)) +
                    inputTools(input) +
                    screenTools(ScreenController(client, bridge) { permissions }) +
                    settingsTools(SettingsController(client), bridge) +
                    scriptTools(scripts, ScriptStore(loader.configDir.resolve(MOD_ID).resolve("scripts"))) +
                    buildTools(builds) + buildViewTools(builds, buildWorld::source, BuildCamera(client, bridge, capture), schematics) + listOf(
                    LogsReadTool(logs) { listOf(client.user.accessToken, config.token) },
                    ChatReadTool(chat),
                    ChatSendTool { message -> bridge.call { sendChatMessage(client, message) } },
                    CommandRunTool(chat, { command -> bridge.call { runCommand(client, command) } }),
                    ScreenshotTool(capture::capture),
                    PanoramaTool(OffscreenCamera(client, bridge)),
                    MapTool { radius -> bridge.call { readTerrain(client, radius) } },
                    GotoTool(Navigator(client, bridge, scheduler)::goTo),
                ),
                onToolFailure = { name, e -> logger.error("Tool {} failed", name, e) },
                beforeControl = {
                    if (!ControlState.enabled) {
                        throw ToolException("The player disabled remote control with the panic key. Do not retry until they enable it again.")
                    }
                    ControlState.begin()
                },
                afterControl = ControlState::end,
                denial = { permissions.denial(it) },
            )
            access = object : ConfigAccess {
                override val current get() = config

                override fun apply(config: ServerConfig) = applyConfig(config, path, handler)
            }
            server = startServer(config, handler)
        } catch (e: Exception) {
            logger.error("Could not start the MCP server", e)
        }
    }

    private fun use(newConfig: ServerConfig) {
        config = newConfig
        permissions = Permissions(newConfig.disabledCategories, newConfig.disabledTools)
    }

    private fun startServer(config: ServerConfig, handler: McpHandler) =
        McpHttpServer(config.port, config.token.takeIf { config.requireToken }, handler::handle).also {
            it.start()
            logger.info("MCP server listening on http://127.0.0.1:{}/mcp", it.port)
        }

    private fun applyConfig(newConfig: ServerConfig, path: Path, handler: McpHandler): String? {
        val old = config
        val needsRestart = server == null || newConfig.port != old.port ||
            newConfig.requireToken != old.requireToken || newConfig.token != old.token
        if (needsRestart) {
            server?.stop()
            server = null
            try {
                server = startServer(newConfig, handler)
            } catch (e: IOException) {
                logger.warn("Could not listen on port {}", newConfig.port, e)
                server = runCatching { startServer(old, handler) }.getOrNull()
                return "Could not listen on port ${newConfig.port}. Is another program using it?"
            }
        }
        use(newConfig)
        return try {
            newConfig.save(path)
            null
        } catch (e: IOException) {
            logger.error("Could not save the McMCP config", e)
            "Applied, but the settings could not be saved. Check the game log."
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
