package io.github.dnlblasco.mcmcp.transport

import com.google.gson.GsonBuilder
import java.nio.file.Files
import java.nio.file.Path
import java.security.SecureRandom
import java.util.Base64

class ServerConfig(val port: Int, val requireToken: Boolean, val token: String) {
    // Deliberately omits the token, so the config is safe to log.
    override fun toString() = "ServerConfig(port=$port, requireToken=$requireToken)"

    companion object {
        const val DEFAULT_PORT = 25599

        private class Stored(val port: Int? = null, val requireToken: Boolean? = null, val token: String? = null)

        private val gson = GsonBuilder().setPrettyPrinting().create()

        /** Reads the config at [path], filling in and persisting any missing value. */
        fun loadOrCreate(path: Path): ServerConfig {
            val stored = if (Files.exists(path)) {
                try {
                    gson.fromJson(Files.readString(path), Stored::class.java)
                } catch (e: Exception) {
                    // The parser message can quote file contents, token included.
                    throw IllegalStateException("$path is not valid JSON. Fix or delete it.")
                }
            } else {
                null
            }

            val port = stored?.port ?: DEFAULT_PORT
            check(port in 1..65535) { "Invalid port $port in $path" }
            val requireToken = stored?.requireToken ?: false
            val token = stored?.token?.takeIf { it.isNotBlank() } ?: generateToken()

            if (stored?.port != port || stored.requireToken != requireToken || stored.token != token) {
                Files.createDirectories(path.toAbsolutePath().parent)
                Files.writeString(path, gson.toJson(Stored(port, requireToken, token)))
            }
            return ServerConfig(port, requireToken, token)
        }

        private fun generateToken(): String {
            val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }
    }
}
