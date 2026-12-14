package io.github.dnlblasco.mcmcp.protocol

import com.google.gson.JsonObject

interface Tool {
    val name: String
    val description: String
    val inputSchema: JsonObject

    /** Whether the tool acts on the game, as opposed to only observing it. */
    val controlsGame: Boolean get() = false

    /** Runs the tool. Thrown exceptions are reported to the client as `isError` results. */
    fun call(arguments: JsonObject): ToolResult
}

class ToolResult(val text: String, val isError: Boolean = false, val images: List<Image> = emptyList())

class Image(val mimeType: String, val bytes: ByteArray)

/** A failure whose message is meant to be shown to the client as is. */
open class ToolException(message: String) : RuntimeException(message)
