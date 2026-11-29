package io.github.dnlblasco.mcmcp.transport

import java.nio.file.Files
import java.nio.file.Path
import java.security.SecureRandom
import java.util.Base64

class ServerConfig(
    val port: Int,
    val requireToken: Boolean,
    val token: String,
    val disabledCategories: Set<String> = emptySet(),
    val disabledTools: Set<String> = emptySet(),
) {
    // Deliberately omits the token, so the config is safe to log.
    override fun toString() =
        "ServerConfig(port=$port, requireToken=$requireToken, disabledCategories=$disabledCategories, disabledTools=$disabledTools)"

    fun save(path: Path) {
        fun list(values: Set<String>) = values.sorted().joinToString(prefix = "[", postfix = "]", transform = ::tomlString)
        Files.createDirectories(path.toAbsolutePath().parent)
        Files.write(path,
            """
            |# McMCP configuration. It can also be edited in game: Options > McMCP...
            |# Changes made to this file by hand are read when the game starts.
            |
            |# Port of the MCP server. It only listens on 127.0.0.1.
            |port = $port
            |
            |# Whether clients must send "Authorization: Bearer <token>". Keep the token private.
            |requireToken = $requireToken
            |token = ${tomlString(token)}
            |
            |# Permissions to switch off: play, menus, chat, commands, worlds, settings, scripts, build.
            |disabledCategories = ${list(disabledCategories)}
            |
            |# Individual tools to switch off, for example ["goto", "command_run"].
            |disabledTools = ${list(disabledTools)}
            |""".trimMargin().toByteArray(Charsets.UTF_8),
        )
    }

    companion object {
        const val DEFAULT_PORT = 25599

        private val KEYS = setOf("port", "requireToken", "token", "disabledCategories", "disabledTools")

        /** Reads the config at [path], filling in and persisting any missing value. */
        fun loadOrCreate(path: Path): ServerConfig {
            // Error messages here must never quote the file contents, which include the token.
            fun invalid(reason: String): Nothing = throw IllegalStateException("$path is not valid, $reason. Fix or delete it.")

            val stored = if (Files.exists(path)) {
                try {
                    parseToml(String(Files.readAllBytes(path), Charsets.UTF_8))
                } catch (e: IllegalArgumentException) {
                    invalid(e.message.orEmpty())
                }
            } else {
                emptyMap()
            }

            fun <T : Any> value(key: String, type: Class<T>): T? =
                stored[key]?.let { if (type.isInstance(it)) type.cast(it) else invalid("'$key' has the wrong type") }

            fun strings(key: String): Set<String> =
                value(key, List::class.java).orEmpty().map { it as? String ?: invalid("'$key' must only contain strings") }.toSet()

            val port = value("port", java.lang.Long::class.java)?.toLong() ?: DEFAULT_PORT.toLong()
            if (port !in 1..65535) invalid("'port' must be between 1 and 65535")
            val config = ServerConfig(
                port = port.toInt(),
                requireToken = value("requireToken", java.lang.Boolean::class.java)?.booleanValue() ?: false,
                token = value("token", String::class.java)?.takeIf { it.isNotBlank() } ?: generateToken(),
                disabledCategories = strings("disabledCategories"),
                disabledTools = strings("disabledTools"),
            )
            if (!stored.keys.containsAll(KEYS) || stored["token"] != config.token) config.save(path)
            return config
        }

        fun generateToken(): String {
            val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }
    }
}
