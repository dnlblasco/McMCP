package io.github.dnlblasco.mcmcp.gametest

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.ByteArrayInputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import kotlin.concurrent.thread
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.util.Base64
import java.util.concurrent.CompletableFuture
import javax.imageio.ImageIO
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.commands.arguments.blocks.BlockStateParser
import net.minecraft.core.BlockPos
import net.minecraft.world.level.block.Blocks
import io.github.dnlblasco.mcmcp.McMcpClient
import io.github.dnlblasco.mcmcp.game.ControlState
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.options.OptionsScreen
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

        testMenus(game)
        testSettings(game, context)
        testPermissions(game, context)
        testFailedConnections(game)

        context.worldBuilder().adjustSettings { it.isAllowCommands = true }.create().use { world ->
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

            game.json("chat_read").let { before ->
                check(!game.call("chat_send", """{"message":"message sent by the tool"}""")["isError"].asBoolean)
                context.waitTicks(20)
                val after = game.json("chat_read", """{"since":${before["cursor"].asLong}}""")
                check(after.getAsJsonArray("messages").any { "message sent by the tool" in it.asJsonObject["text"].asString }) { after }
            }

            val command = game.json("command_run", """{"command":"/time set day"}""")
            check(command.getAsJsonArray("messages").any { "time" in it.asJsonObject["text"].asString.lowercase() }) { command }

            check(game.error("server_connect", """{"address":"127.0.0.1:1"}""").contains("Already in a world"))

            testInput(game, context, world)
            testScripts(game, context)
            testBuilds(game, context, world)
            testContainers(game, context, world)
            testNavigation(game, context, world)
            testFindBlocks(game, context, world)

            testPanorama(game, context, world)

            val menu = game.json("key_press", """{"key":"key.keyboard.escape"}""")
            check(menu["screen"].asString == "PauseScreen") { menu }
            context.runOnClient<RuntimeException> { it.gui.setScreen(null) }
            context.waitTicks(5)
        }

        testWorldTools(game)
    }

    private fun testInput(game: Game, context: ClientGameTestContext, world: TestSingleplayerContext) {
        listOf(
            "kill @e[type=minecraft:pig]",
            "clear @a",
            "effect clear @a",
            "fill -6 199 -6 6 199 12 minecraft:stone",
            "fill -6 200 -6 6 205 12 minecraft:air",
            "setblock 0 201 7 minecraft:dirt",
            "tp @a 0.5 200 0.5 0 0",
        ).forEach(world.server::runCommand)
        context.waitTicks(40)

        fun JsonObject.z(key: String) = getAsJsonObject(key)["z"].asDouble

        val walk = game.json("move", """{"direction":"forward","duration_ms":750}""")
        check(walk.z("to") - walk.z("from") > 1.5) { walk }
        check(walk.z("to") < 7) { walk }

        val aim = game.json("look_at", """{"x":0.5,"y":201.5,"z":7.5}""")
        check(aim.getAsJsonObject("target")["id"]?.asString == "minecraft:dirt") { aim }

        val mined = game.json("click", """{"button":"left","hold_ms":8000}""")
        check(mined["block_broken"].asBoolean) { mined }

        val turned = game.json("look", """{"yaw":180,"pitch":0}""")
        check(turned["yaw"].asFloat == 180f) { turned }

        world.server.runCommand("item replace entity @a hotbar.3 with minecraft:apple 2")
        context.waitTicks(10)
        val held = game.json("hotbar_select", """{"slot":3}""")
        check(held["count"].asInt == 2) { held }

        // A running action can be cancelled from another request.
        val long = game.send("move", """{"direction":"left","duration_ms":10000,"sneak":true}""")
        context.waitTicks(30)
        check(game.error("look", """{"yaw":0,"pitch":0}""").startsWith("Another action is still running"))
        check(game.json("release_all")["cancelled_action"].asBoolean)
        check(game.await("move", long).toString().contains("Cancelled by release_all"))
        check(context.computeOnClient<Boolean, RuntimeException> { !it.options.keyLeft.isDown && !it.options.keyShift.isDown }) { "keys were left pressed" }

        // The panic key stops the running action and blocks new ones, but not observation.
        val interrupted = game.send("move", """{"direction":"right","duration_ms":10000,"sneak":true}""")
        context.waitTicks(30)
        context.input.pressKey(InputConstants.KEY_F10)
        context.waitTicks(5)
        check(game.await("move", interrupted).toString().contains("panic key"))
        check(game.error("move", """{"direction":"back","duration_ms":100}""").contains("disabled remote control"))
        check(game.error("chat_send", """{"message":"nope"}""").contains("disabled remote control"))
        check(!game.json("status")["control_enabled"].asBoolean)
        game.json("player_get")
        context.input.pressKey(InputConstants.KEY_F10)
        context.waitTicks(5)
        check(game.json("status")["control_enabled"].asBoolean)

        val pressed = game.json("key_press", """{"action":"key.inventory"}""")
        check(pressed["screen"].asString == "InventoryScreen") { pressed }
        check(game.error("click", """{"button":"left"}""").startsWith("A screen is open"))
        context.runOnClient<RuntimeException> { it.gui.setScreen(null) }
        context.waitTicks(5)
    }

    private fun testScripts(game: Game, context: ClientGameTestContext) {
        val result = game.json("script_run", """{"code":"mc.look({ yaw = 90, pitch = 0 }) return mc.player_get().yaw"}""")
        check(result["result"].asFloat == 90f) { result }

        // The panic key ends a script, even one that catches every error and keeps going.
        val script = game.send("script_run", """{"code":"while true do pcall(mc.move, { direction = 'right', duration_ms = 10000, sneak = true }) end"}""")
        context.waitTicks(30)
        check(!script.isDone) { "the script should still be running" }
        check(ControlState.isActive) { "the player should be told they are being controlled" }
        check(!context.computeOnClient<Boolean, RuntimeException> { it.mouseHandler.isMouseGrabbed }) { "the mouse should be free" }
        context.runOnClient<RuntimeException> { it.mouseHandler.grabMouse() }
        check(!context.computeOnClient<Boolean, RuntimeException> { it.mouseHandler.isMouseGrabbed }) { "the mouse should stay free" }
        context.input.pressKey(InputConstants.KEY_F10)
        context.waitTicks(5)
        check(!ControlState.isActive) { "the panic key should end the control" }
        check(game.await("script_run", script).toString().contains("panic key"))
        check(context.computeOnClient<Boolean, RuntimeException> { !it.options.keyRight.isDown && !it.options.keyShift.isDown }) { "keys were left pressed" }
        check(game.error("script_run", """{"code":"return 1"}""").contains("disabled remote control"))
        context.input.pressKey(InputConstants.KEY_F10)
        context.waitTicks(5)
        check(game.json("script_run", """{"code":"return 1"}""")["result"].asInt == 1)
    }

    private fun testBuilds(game: Game, context: ClientGameTestContext, world: TestSingleplayerContext) {
        fun blockAt(x: Int, y: Int, z: Int) = world.server.computeOnServer<String, RuntimeException> {
            BlockStateParser.serialize(it.overworld().getBlockState(BlockPos(x, y, z)))
        }
        val floor = """{"operations":[{"op":"fill","from":[40,210,40],"to":[49,210,49],"block":"stone_bricks"}]}"""

        check(game.error("build_apply", floor).contains("needs creative mode"))
        check(blockAt(40, 210, 40) == "minecraft:air")
        world.server.runCommand("gamemode creative @a")
        context.waitTicks(10)

        check(game.json("build_apply", floor)["changed"].asInt == 100)
        check(blockAt(49, 210, 49) == "minecraft:stone_bricks")

        check(game.error("build_apply", """{"operations":[{"op":"set","pos":[41,211,41],"block":"gold_block"},{"op":"set","pos":[42,211,41],"block":"not_a_block"}]}""").contains("Nothing was built"))
        check(blockAt(41, 211, 41) == "minecraft:air")

        game.json("build_apply", """{"operations":[{"op":"line","from":[42,211,42],"to":[45,211,42],"block":"oak_fence"}]}""")
        check(blockAt(43, 211, 42).let { "east=true" in it && "west=true" in it }) { blockAt(43, 211, 42) }

        game.json("build_history", """{"action":"undo"}""")
        check(blockAt(43, 211, 42) == "minecraft:air")
        game.json("build_history", """{"action":"redo"}""")
        check(blockAt(43, 211, 42).startsWith("minecraft:oak_fence"))

        world.server.runCommand("setblock 44 211 46 minecraft:chest")
        context.waitTicks(5)
        check(game.json("build_apply", """{"operations":[{"op":"set","pos":[44,211,46],"block":"stone"}]}""").has("skipped"))
        check(blockAt(44, 211, 46).startsWith("minecraft:chest"))

        game.json("build_protect", """{"action":"add","name":"keep","from":[47,211,47],"to":[48,215,48]}""")
        check(game.error("build_apply", """{"operations":[{"op":"set","pos":[47,212,47],"block":"stone"}]}""").contains("protected region 'keep'"))
        game.json("build_protect", """{"action":"remove","name":"keep"}""")

        // A large build, from a script.
        val big = game.json("script_run", """{"code":"return mc.build_apply({ operations = { { op = 'fill', from = {60,210,60}, to = {109,239,109}, block = 'stone' } } }).changed"}""")
        check(big["result"].asInt == 75_000) { big }
        game.json("build_history", """{"action":"undo"}""")
        check(blockAt(80, 220, 80) == "minecraft:air")

        val corners = """"from":[40,210,40],"to":[49,212,49]"""
        check(game.json("build_query", "{$corners}")["blocks"].asInt >= 100)
        check(game.json("build_check", "{$corners}")["floating_blocks"].asInt == 0)

        val exported = game.json("build_schematic", """{"action":"export","name":"gametest",$corners}""")
        check(exported["blocks"].asInt >= 100) { exported }
        game.json("build_schematic", """{"action":"import","name":"gametest","at":[40,250,40]}""")
        check(blockAt(49, 250, 49) == "minecraft:stone_bricks")
        game.json("build_history", """{"action":"undo"}""")

        val view = game.call("build_view", """{"preset":"iso_se",$corners,"max_width":320}""")
        check(!view["isError"].asBoolean && view.getAsJsonArray("content").size() == 2) { view }
        check(context.computeOnClient<Boolean, RuntimeException> { ControlState.cameraPose == null }) { "the camera was not given back" }

        game.json("player_get").let { check(it.getAsJsonObject("position")["y"].asDouble < 240) { it } }
        check(!game.call("build_view", """{"position":[20,250,20],"target":[45,210,45],"max_width":320}""")["isError"].asBoolean)
        context.waitTicks(20)
        game.json("player_get").getAsJsonObject("position").let {
            check(it["x"].asDouble in 19.5..21.5 && it["y"].asDouble in 247.5..250.5 && it["z"].asDouble in 19.5..21.5) { "the player should be left at the viewpoint: $it" }
        }
        check(context.computeOnClient<Boolean, RuntimeException> { it.player!!.abilities.flying }) { "the player should be flying" }

        // The way blocks are placed on a multiplayer server.
        val buildWorld = McMcpClient.buildWorld!!
        buildWorld.forceCommands = true
        world.server.runCommand("tp @a 45 215 45")
        context.waitTicks(40)
        try {
            val hut = game.json("build_apply", """{"operations":[
                {"op":"fill","from":[30,212,30],"to":[36,212,36],"block":"oak_planks"},
                {"op":"walls","from":[30,213,30],"to":[36,215,36],"block":"cobblestone"},
                {"op":"door","pos":[33,213,30],"facing":"north","block":"oak_door"},
                {"op":"set","pos":[33,213,33],"block":"torch"}]}""")
            check(!hut.has("failed")) { hut }
            check(blockAt(30, 214, 30) == "minecraft:cobblestone")
            check(blockAt(33, 214, 30).startsWith("minecraft:oak_door")) { blockAt(33, 214, 30) }
            check(blockAt(33, 213, 33) == "minecraft:torch")
            game.json("build_history", """{"action":"undo"}""")
            check(blockAt(30, 214, 30) == "minecraft:air")
            check(blockAt(30, 212, 30) == "minecraft:air")

            // Leaving creative halfway stops the build, and what was placed can still be undone.
            val positions = (0 until 1600).filter { (it / 40 + it % 40) % 2 == 0 }.joinToString(",") { "[${20 + it % 40},225,${20 + it / 40}]" }
            val build = game.send("build_apply", """{"operations":[{"op":"blocks","block":"gold_block","positions":[$positions]}]}""")
            var waited = 0
            while (blockAt(20, 225, 20) != "minecraft:gold_block") {
                check(!build.isDone && waited++ < 400) { "the build never started" }
                context.waitTick()
            }
            world.server.runCommand("gamemode survival @a")
            val result = game.await("build_apply", build)
            check(result["isError"].asBoolean && "creative" in result.toString()) { result }
            world.server.runCommand("gamemode creative @a")
            context.waitTicks(10)
            game.json("build_history", """{"action":"undo"}""")
            val left = world.server.computeOnServer<Int, RuntimeException> { server ->
                (0 until 1600).count { server.overworld().getBlockState(BlockPos(20 + it % 40, 225, 20 + it / 40)).block == Blocks.GOLD_BLOCK }
            }
            check(left == 0) { "$left blocks were not undone" }
        } finally {
            buildWorld.forceCommands = false
        }

        world.server.runCommand("gamemode survival @a")
        context.waitTicks(10)
        check(game.error("build_history", """{"action":"undo"}""").contains("needs creative mode"))
    }

    private fun testNavigation(game: Game, context: ClientGameTestContext, world: TestSingleplayerContext) {
        listOf(
            "fill -12 219 -12 12 219 24 minecraft:stone",
            "fill -12 220 -12 12 226 24 minecraft:air",
            // A wall with a gap at one end, and a two step climb behind it.
            "fill -12 220 6 8 223 6 minecraft:stone",
            "fill -12 220 12 12 220 24 minecraft:stone",
            "fill -12 221 14 12 221 24 minecraft:stone",
            "tp @a 0.5 220 0.5 0 0",
        ).forEach(world.server::runCommand)
        context.waitTicks(40)

        val walked = game.json("goto", """{"x":0,"y":222,"z":18}""")
        check(walked["arrived"].asBoolean) { walked }
        val position = game.json("player_get").getAsJsonObject("position")
        check(position["z"].asDouble in 18.0..19.0 && position["y"].asDouble == 222.0) { position }

        world.server.runCommand("fill -12 219 -30 12 230 -24 minecraft:air")
        world.server.runCommand("fill -1 225 -1 1 227 1 minecraft:air")
        val unreachable = game.json("goto", """{"x":0,"y":240,"z":0,"timeout":60}""")
        check(!unreachable["arrived"].asBoolean) { unreachable }
        check(context.computeOnClient<Boolean, RuntimeException> { !it.options.keyUp.isDown && !it.options.keyJump.isDown }) { "keys were left pressed" }
    }

    private fun testFindBlocks(game: Game, context: ClientGameTestContext, world: TestSingleplayerContext) {
        listOf(
            "fill -12 239 -12 12 239 12 minecraft:stone",
            "fill -12 240 -12 12 246 12 minecraft:air",
            "setblock 5 240 0 minecraft:gold_block",
            // Tall grass in the line of sight must not hide it.
            "fill 3 239 -2 3 239 2 minecraft:grass_block",
            "fill 3 240 -2 3 240 2 minecraft:tall_grass[half=lower]",
            "fill 3 241 -2 3 241 2 minecraft:tall_grass[half=upper]",
            // Completely buried.
            "fill -7 240 -1 -5 242 1 minecraft:stone",
            "setblock -6 241 0 minecraft:diamond_ore",
            "tp @a 0.5 240 0.5 0 0",
        ).forEach(world.server::runCommand)
        context.waitTicks(40)

        fun find(arguments: String) = game.json("find_blocks", arguments).getAsJsonArray("blocks").map { it.asJsonObject }

        val gold = find("""{"block":"minecraft:gold_block","radius":16}""").single()
        check(gold["x"].asInt == 5 && gold["y"].asInt == 240 && gold["z"].asInt == 0) { gold }
        check(find("""{"block":"minecraft:diamond_ore","radius":16}""").isEmpty()) { "a buried block must not be visible" }
        check(find("""{"block":"minecraft:diamond_ore","radius":16,"visible_only":false}""").single()["x"].asInt == -6)
        check(find("""{"block":"#minecraft:diamond_ores","radius":16,"visible_only":false}""").size == 1)
        check(game.error("find_blocks", """{"block":"minecraft:not_a_block"}""").startsWith("There is no block"))

        val map = game.call("map", """{"radius":32}""")
        check(!map["isError"].asBoolean) { map }
        val png = Base64.getDecoder().decode(map.getAsJsonArray("content")[1].asJsonObject["data"].asString)
        check(ImageIO.read(ByteArrayInputStream(png)).width > 500)
        Files.write(FabricLoader.getInstance().gameDir.resolve("map.png"), png)
    }

    private fun testPanorama(game: Game, context: ClientGameTestContext, world: TestSingleplayerContext) {
        listOf(
            "time set noon",
            "fill -12 259 -12 12 259 12 minecraft:stone",
            "fill -12 260 -12 12 272 12 minecraft:air",
            "fill -12 260 -5 12 272 -5 minecraft:red_concrete",
            "fill -12 260 5 12 272 5 minecraft:blue_concrete",
            "tp @a 0.5 260 0.5 33 7",
        ).forEach(world.server::runCommand)
        context.waitTicks(100)

        val result = game.call("panorama", """{"views":4,"pitch":0}""")
        check(!result["isError"].asBoolean) { result }
        val data = Base64.getDecoder().decode(result.getAsJsonArray("content")[1].asJsonObject["data"].asString)
        Files.write(FabricLoader.getInstance().gameDir.resolve("panorama.jpg"), data)
        val image = ImageIO.read(ByteArrayInputStream(data))
        // Views are laid out in two columns: south, west, north, east.
        fun center(column: Int, row: Int) = image.getRGB(image.width * (2 * column + 1) / 4, image.height * (2 * row + 1) / 4 + 30)
        val south = center(0, 0)
        val north = center(0, 1)
        check((south and 0xFF) > (south shr 16 and 0xFF) + 30) { "south view should be blue: " + Integer.toHexString(south) }
        check((north shr 16 and 0xFF) > (north and 0xFF) + 30) { "north view should be red: " + Integer.toHexString(north) }

        val player = game.json("player_get")
        check(player["yaw"].asFloat == 33f && player["pitch"].asFloat == 7f) { "panorama moved the player's camera: $player" }

        val raised = game.call("panorama", """{"views":4,"pitch":40,"height":10}""")
        check(!raised["isError"].asBoolean) { raised }
        Files.write(FabricLoader.getInstance().gameDir.resolve("panorama-raised.jpg"),
            Base64.getDecoder().decode(raised.getAsJsonArray("content")[1].asJsonObject["data"].asString))
    }

    private fun testSettings(game: Game, context: ClientGameTestContext) {
        fun value(name: String) = game.json("settings_get", """{"name":"$name"}""")["value"]

        val original = value("renderDistance").asInt
        val target = if (original == 7) 9 else 7
        val changed = game.json("settings_set", """{"name":"renderDistance","value":$target}""")
        check(changed["previous"].asInt == original && changed["value"].asInt == target) { changed }
        check(context.computeOnClient<Int, RuntimeException> { it.options.renderDistance().get() } == target)
        val saved = Files.readAllLines(FabricLoader.getInstance().gameDir.resolve("options.txt"))
        check("renderDistance:$target" in saved) { "renderDistance was not saved" }

        check(game.error("settings_set", """{"name":"renderDistance","value":9999}""").contains("not a valid value"))
        check(game.error("settings_set", """{"name":"renderDistance","value":"far"}""").contains("not a valid value"))
        check(value("renderDistance").asInt == target) { "an invalid value must not change the setting" }
        game.json("settings_set", """{"name":"renderDistance","value":$original}""")

        game.json("settings_set", """{"name":"bobView","value":false}""")
        check(!value("bobView").asBoolean)
        game.json("settings_set", """{"name":"bobView","value":true}""")

        check(game.json("settings_list", """{"filter":"soundVolume"}""").getAsJsonObject("settings").has("soundVolume.master"))
        check(game.error("settings_get", """{"name":"render"}""").contains("Did you mean"))
        check(game.error("settings_set", """{"name":"telemetryOptInExtra","value":true}""").contains("only the player"))

        fun jumpKey() = game.json("keybinds_list").getAsJsonArray("keybinds").map { it.asJsonObject }
            .single { it["action"].asString == "key.jump" }["key"].asString
        game.json("keybinds_set", """{"action":"key.jump","key":"key.keyboard.j"}""")
        check(jumpKey() == "key.keyboard.j")
        game.json("keybinds_set", """{"action":"key.jump","key":"default"}""")
        check(jumpKey() == "key.keyboard.space")
        check(game.error("keybinds_set", """{"action":"key.jump","key":"key.keyboard.f10"}""").contains("reserved"))
        check(game.error("keybinds_set", """{"action":"key.mcmcp.panic","key":"unbound"}""").contains("only they can rebind"))
        check(game.error("keybinds_set", """{"action":"key.jump","key":"nonsense"}""").startsWith("Unknown key"))
    }

    private fun testPermissions(game: Game, context: ClientGameTestContext) {
        check(game.error("status", """{"verbose":true}""") == "status has no argument 'verbose'. It takes no arguments.")

        fun clickButton(text: String) {
            context.clickScreenButton(text)
            context.waitTicks(5)
        }
        fun openConfig() {
            context.runOnClient<RuntimeException> {
                it.gui.setScreen(OptionsScreen(it.gui.screen()!!, it.options))
            }
            context.waitTicks(5)
            clickButton("McMCP...")
        }
        val title = context.computeOnClient<Screen, RuntimeException> { it.gui.screen()!! }

        openConfig()
        // The AI can neither read nor operate the screen that grants its permissions.
        val described = game.json("screen_get")
        check(described["screen"].asString == "McMcpConfigScreen" && !described.has("widgets")) { described }
        check(game.error("screen_click", """{"x":100,"y":100}""").contains("only the player"))
        check(game.error("screen_close").contains("only the player"))
        context.takeScreenshot("mcmcp-config")

        // The player switches to read-only.
        clickButton("Read-only")
        clickButton("Done")
        check(game.error("move", """{"direction":"back","duration_ms":100}""").contains("'play' permission"))
        check(game.error("chat_send", """{"message":"nope"}""").contains("'chat' permission"))
        check(game.error("screen_close").contains("'menus' permission"))
        game.json("status")

        openConfig()
        clickButton("Tools...")
        context.takeScreenshot("mcmcp-tools")
        clickButton("Back")
        clickButton("Allow all")
        clickButton("Done")

        // With only settings switched off, the options menus cannot be used as a way around it.
        game.json("screen_get")
        game.withConfig(context, """"disabledCategories":["settings"]""") {
            check(game.error("settings_set", """{"name":"bobView","value":false}""").contains("'settings' permission"))
            check(game.error("screen_click", """{"x":100,"y":100}""").contains("'settings' permission"))
        }
        context.runOnClient<RuntimeException> { it.gui.setScreen(title) }
        context.waitTicks(5)
    }

    private fun JsonObject.widgets() = getAsJsonArray("widgets").map { it.asJsonObject }

    private fun testMenus(game: Game) {
        val title = game.json("screen_get")
        check(title["screen"].asString == "TitleScreen") { title }
        val singleplayer = title.widgets().first { it["text"]?.asString == "Singleplayer" }["id"].asInt

        var screen = game.json("screen_click", """{"widget_id":$singleplayer}""")
        check(screen["screen"].asString != "TitleScreen") { screen }
        check(game.error("screen_click", """{"widget_id":$singleplayer}""").contains("no longer exists"))

        val field = screen.widgets().first { it.has("value") }["id"].asInt
        screen = game.json("screen_type", """{"widget_id":$field,"text":"typed by the test"}""")
        check(screen.widgets().first { it["id"].asInt == field }["value"].asString == "typed by the test") { screen }

        game.json("screen_scroll", """{"amount":-1}""")
        repeat(4) {
            if (screen["screen"].asString != "TitleScreen") screen = game.json("screen_close")
        }
        check(screen["screen"].asString == "TitleScreen") { screen }
    }

    private fun testContainers(game: Game, context: ClientGameTestContext, world: TestSingleplayerContext) {
        listOf(
            "clear @a",
            "kill @e[type=minecraft:item]",
            "setblock 0 200 3 minecraft:chest",
            "give @a minecraft:diamond 5",
            "tp @a 0.5 200 0.5 0 0",
        ).forEach(world.server::runCommand)
        context.waitTicks(40)

        game.json("hotbar_select", """{"slot":8}""")
        game.json("look_at", """{"x":0.5,"y":200.5,"z":3.5}""")
        game.json("click", """{"button":"right"}""")

        fun JsonObject.slots() = getAsJsonObject("container").getAsJsonArray("slots").map { it.asJsonObject }

        var screen = game.json("screen_get")
        check(screen["screen"].asString == "ContainerScreen") { screen }
        check(screen.widgets().none { it["type"].asString == "SlotWidget" }) { screen }
        val diamonds = screen.slots().first { it["id"].asString == "minecraft:diamond" }
        check(diamonds["owner"].asString == "player") { screen }

        screen = game.json("slot_click", """{"slot":${diamonds["slot"].asInt},"mode":"quick_move"}""")
        check(screen.slots().single { it["id"].asString == "minecraft:diamond" }["owner"].asString == "container") { screen }
        val verified = game.json("command_run", """{"command":"execute if items block 0 200 3 container.* minecraft:diamond"}""")
        check("Test passed" in verified.toString()) { verified }

        check(game.error("slot_click", """{"slot":900}""").contains("does not exist"))
        check(game.json("screen_close")["screen"].isJsonNull)
        check(game.error("screen_close") == "No screen is open.")

        // Crafting in the 2x2 grid of the inventory: one log becomes planks.
        world.server.runCommand("give @a minecraft:acacia_log 1")
        context.waitTicks(10)
        game.json("key_press", """{"action":"key.inventory"}""")
        screen = game.json("screen_get")
        val log = screen.slots().first { it["id"].asString == "minecraft:acacia_log" }["slot"].asInt
        game.json("slot_click", """{"slot":$log}""")
        screen = game.json("slot_click", """{"slot":1}""")
        check(screen.slots().any { it["slot"].asInt == 0 && it["id"].asString == "minecraft:acacia_planks" }) { screen }
        screen = game.json("slot_click", """{"slot":0,"mode":"quick_move"}""")
        check(screen.slots().any { it["id"].asString == "minecraft:acacia_planks" && it["count"].asInt == 4 && it["slot"].asInt >= 9 }) { screen }
        game.json("screen_close")

        // Submitting a text field: Enter in the chat box sends the message.
        val before = game.json("chat_read")["cursor"].asLong
        game.json("key_press", """{"action":"key.chat"}""")
        game.json("screen_type", """{"text":"submitted by the test","submit":true}""")
        context.waitTicks(20)
        val sent = game.json("chat_read", """{"since":$before}""")
        check("submitted by the test" in sent.toString()) { sent }
    }

    private fun testFailedConnections(game: Game) {
        game.json("server_list")

        val closedPort = ServerSocket(0).use { it.localPort }
        val refused = game.error("server_connect", """{"address":"127.0.0.1:$closedPort"}""")
        check(refused.startsWith("Could not join")) { refused }

        ServerSocket(0).use { server ->
            thread(isDaemon = true) { server.accept().use(::kick) }
            val kicked = game.error("server_connect", """{"address":"127.0.0.1:${server.localPort}"}""")
            check("banned for testing" in kicked) { kicked }
        }

        // Accepts the TCP connection through its backlog and then never answers.
        ServerSocket(0).use { server ->
            val silent = game.error("server_connect", """{"address":"127.0.0.1:${server.localPort}","timeout":3}""")
            check(silent.startsWith("Timed out")) { silent }
        }
        check(game.json("status")["screen"].asString == "TitleScreen") { "a failed connection must end on the title screen" }
    }

    /** Minimal server: reads the handshake and login start, then answers with a login disconnect packet. */
    private fun kick(socket: Socket) {
        val input = socket.getInputStream()
        fun readVarInt(): Int {
            var value = 0
            var shift = 0
            do {
                val byte = input.read()
                check(byte >= 0)
                value = value or ((byte and 0x7F) shl shift)
                shift += 7
            } while (byte and 0x80 != 0)
            return value
        }
        repeat(2) { input.readNBytes(readVarInt()) }
        val reason = """{"text":"banned for testing"}""".toByteArray()
        val packet = byteArrayOf(0, reason.size.toByte()) + reason
        socket.getOutputStream().apply {
            write(byteArrayOf(packet.size.toByte()) + packet)
            flush()
        }
        // Wait for the client to hang up, so that the packet is not lost to a connection reset.
        try {
            while (input.read() >= 0) continue
        } catch (e: java.io.IOException) {
            // A reset is as good as a clean close.
        }
    }

    private fun testWorldTools(game: Game) {
        val worlds = game.json("world_list").getAsJsonArray("worlds")
        check(worlds.size() > 0) { "expected the world created by the test to be listed" }
        check(game.error("world_open", """{"name":"../nope"}""").startsWith("There is no world"))

        val id = worlds[0].asJsonObject["id"].asString
        check(game.json("world_open", """{"name":"$id"}""")["state"].asString == "singleplayer")
        check(game.json("server_disconnect")["state"].asString == "menu")
        check(game.error("server_disconnect").startsWith("Not connected"))
    }

    private class Game(val context: ClientGameTestContext) {
        /** Runs [block] with some categories switched off through the config screen, then allows everything again. */
        fun withConfig(context: ClientGameTestContext, description: String, block: () -> Unit) {
            fun edit(vararg buttons: String) {
                val back = context.computeOnClient<Screen, RuntimeException> { it.gui.screen()!! }
                context.runOnClient<RuntimeException> { it.gui.setScreen(OptionsScreen(back, it.options)) }
                context.waitTicks(5)
                (listOf("McMCP...") + buttons + "Done").forEach {
                    context.clickScreenButton(it)
                    context.waitTicks(5)
                }
            }
            check("settings" in description)
            edit("Change settings")
            block()
            edit("Allow all")
        }

        fun call(tool: String, arguments: String = "{}") = await(tool, send(tool, arguments))

        fun send(tool: String, arguments: String): CompletableFuture<HttpResponse<String>> {
            val request = HttpRequest.newBuilder(URI("http://127.0.0.1:25599/mcp"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                    """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"$tool","arguments":$arguments}}""",
                ))
                .build()
            return http.sendAsync(request, HttpResponse.BodyHandlers.ofString())
        }

        fun await(tool: String, response: CompletableFuture<HttpResponse<String>>): JsonObject {
            // The client only makes progress while the test lets it tick.
            var ticks = 0
            while (!response.isDone) {
                check(ticks++ < 4000) { "$tool did not answer" }
                context.waitTick()
            }
            check(response.get().statusCode() == 200) { "$tool returned HTTP ${response.get().statusCode()}" }
            return JsonParser.parseString(response.get().body()).asJsonObject.getAsJsonObject("result")
        }

        fun error(tool: String, arguments: String = "{}"): String {
            val result = call(tool, arguments)
            val text = result.getAsJsonArray("content")[0].asJsonObject["text"].asString
            check(result["isError"].asBoolean) { "$tool should have failed but returned: $text" }
            return text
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
