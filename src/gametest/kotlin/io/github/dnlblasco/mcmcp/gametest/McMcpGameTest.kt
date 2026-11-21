package io.github.dnlblasco.mcmcp.gametest

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.util.Base64
import java.util.concurrent.CompletableFuture
import javax.imageio.ImageIO
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.fabricmc.loader.api.FabricLoader
import org.slf4j.LoggerFactory

/** End to end tests: calls every tool over HTTP against a real client. */
object McMcpGameTest : FabricClientGameTest {
    private val http = HttpClient.newHttpClient()

    override fun runTest(context: ClientGameTestContext) {
        val game = Game(context)

        check(game.json("status")["state"].asString == "menu")
        check(game.call("player_get")["isError"].asBoolean) { "player_get should fail without a world" }

        LoggerFactory.getLogger("mcmcp-test").error("deliberate test error 4817")
        val errors = game.json("logs_read", """{"level":"ERROR","filter":"deliberate test error"}""")
        check(errors.getAsJsonArray("entries").single().asString.contains("4817"))

        context.worldBuilder().create().use { world ->
            context.waitTicks(40)
            world.server.runCommand("gamemode survival @a")
            world.server.runCommand("give @a minecraft:diamond 5")
            world.server.runCommand("effect give @a minecraft:speed 600 1")
            world.server.runCommand("execute at @p run summon minecraft:pig ~2 ~ ~ {NoAI:1b}")
            world.server.runCommand("""tellraw @a "hello from the test"""")
            context.waitTicks(40)

            check(game.json("status")["state"].asString == "singleplayer")

            val player = game.json("player_get")
            check(player["game_mode"].asString == "survival") { player }
            check(player["dimension"].asString == "minecraft:overworld") { player }
            check(player.getAsJsonArray("effects").any { it.asJsonObject["id"].asString == "minecraft:speed" }) { player }

            val inventory = game.json("inventory_get")
            check(inventory.getAsJsonArray("slots").map { it.asJsonObject }
                .any { it["id"].asString == "minecraft:diamond" && it["count"].asInt == 5 }) { inventory }

            val surroundings = game.json("world_look", """{"radius":32}""")
            check(surroundings.getAsJsonArray("entities").any { it.asJsonObject["type"].asString == "minecraft:pig" }) { surroundings }

            context.runOnClient<RuntimeException> { it.player!!.xRot = 90f }
            context.waitTicks(5)
            val target = game.json("world_look").getAsJsonObject("target")
            check(target["kind"].asString != "none") { target }

            val chat = game.json("chat_read")
            check(chat.getAsJsonArray("messages").any { it.asJsonObject["text"].asString == "hello from the test" }) { chat }
            val newer = game.json("chat_read", """{"since":${chat["cursor"].asLong}}""")
            check(newer.getAsJsonArray("messages").isEmpty) { newer }

            game.screenshot("""{"max_width":320}""", expectedWidth = 320)
            game.screenshot("""{"max_width":320,"format":"png","hide_hud":true}""", expectedWidth = 320)
            context.waitTicks(5)
            check(!context.computeOnClient<Boolean, RuntimeException> { it.gui.hud.isHidden }) { "HUD was not restored" }
        }
    }

    private class Game(val context: ClientGameTestContext) {
        fun call(tool: String, arguments: String = "{}"): JsonObject {
            val request = HttpRequest.newBuilder(URI("http://127.0.0.1:25599/mcp"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                    """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"$tool","arguments":$arguments}}""",
                ))
                .build()
            val response: CompletableFuture<HttpResponse<String>> = http.sendAsync(request, HttpResponse.BodyHandlers.ofString())
            // The client only makes progress while the test lets it tick.
            var ticks = 0
            while (!response.isDone) {
                check(ticks++ < 400) { "$tool did not answer" }
                context.waitTick()
            }
            check(response.get().statusCode() == 200) { "$tool returned HTTP ${response.get().statusCode()}" }
            return JsonParser.parseString(response.get().body()).asJsonObject.getAsJsonObject("result")
        }

        fun json(tool: String, arguments: String = "{}"): JsonObject {
            val result = call(tool, arguments)
            val text = result.getAsJsonArray("content")[0].asJsonObject["text"].asString
            check(!result["isError"].asBoolean) { "$tool failed: $text" }
            return JsonParser.parseString(text).asJsonObject
        }

        fun screenshot(arguments: String, expectedWidth: Int) {
            val result = call("screenshot", arguments)
            check(!result["isError"].asBoolean) { result }
            val data = Base64.getDecoder().decode(result.getAsJsonArray("content")[1].asJsonObject["data"].asString)
            val image = ImageIO.read(ByteArrayInputStream(data))
            check(image.width == expectedWidth) { "unexpected width ${image.width}" }
            val colors = (0 until image.width step 7).flatMap { x -> (0 until image.height step 7).map { image.getRGB(x, it) } }.toSet()
            check(colors.size > 3) { "screenshot looks blank" }
            val name = if ("hide_hud" in arguments) "no-hud.png" else "hud.jpg"
            Files.write(FabricLoader.getInstance().gameDir.resolve(name), data)
        }
    }
}
