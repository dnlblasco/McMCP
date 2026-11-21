package io.github.dnlblasco.mcmcp.tools

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import io.github.dnlblasco.mcmcp.protocol.ToolException

internal fun JsonObject.long(key: String, range: LongRange): Long? {
    val value = get(key) ?: return null
    val number = value.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
        ?.let { runCatching { it.asBigDecimal.longValueExact() }.getOrNull() }
    if (number == null || number !in range) {
        throw ToolException("'$key' must be an integer between ${range.first} and ${range.last}")
    }
    return number
}

internal fun JsonObject.int(key: String, default: Int, range: IntRange): Int =
    long(key, range.first.toLong()..range.last.toLong())?.toInt() ?: default

internal fun JsonObject.string(key: String): String? {
    val value = get(key) ?: return null
    if (!value.isJsonPrimitive || !value.asJsonPrimitive.isString) throw ToolException("'$key' must be a string")
    return value.asString
}

internal fun JsonObject.boolean(key: String, default: Boolean): Boolean {
    val value = get(key) ?: return default
    if (!value.isJsonPrimitive || !value.asJsonPrimitive.isBoolean) throw ToolException("'$key' must be a boolean")
    return value.asBoolean
}

internal fun schema(required: List<String> = emptyList(), properties: JsonObject.() -> Unit = {}) = JsonObject().apply {
    addProperty("type", "object")
    add("properties", JsonObject().apply(properties))
    if (required.isNotEmpty()) add("required", JsonArray().apply { required.forEach(::add) })
    addProperty("additionalProperties", false)
}

internal fun JsonObject.property(
    name: String,
    type: String,
    description: String,
    range: IntRange? = null,
    options: List<String>? = null,
) = add(name, JsonObject().apply {
    addProperty("type", type)
    addProperty("description", description)
    range?.let {
        addProperty("minimum", it.first)
        addProperty("maximum", it.last)
    }
    options?.let { add("enum", JsonArray().apply { it.forEach(::add) }) }
})
