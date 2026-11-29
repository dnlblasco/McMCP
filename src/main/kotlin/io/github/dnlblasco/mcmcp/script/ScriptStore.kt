package io.github.dnlblasco.mcmcp.script

import io.github.dnlblasco.mcmcp.protocol.ToolException
import java.util.stream.Collectors
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/** Scripts saved as `<name>.lua` files in [directory]. */
class ScriptStore(private val directory: Path) {
    fun names(): List<String> {
        if (!Files.isDirectory(directory)) return emptyList()
        return Files.list(directory).use { files ->
            files.filter { Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) }
                .map { it.fileName.toString() }
                .filter { it.endsWith(SUFFIX) && NAME.matches(it.removeSuffix(SUFFIX)) }
                .map { it.removeSuffix(SUFFIX) }
                .sorted()
                .collect(Collectors.toList())
        }
    }

    fun read(name: String): String {
        val path = path(name)
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            val saved = names()
            val hint = if (saved.isEmpty()) "No scripts are saved yet." else "Saved scripts: ${saved.joinToString()}."
            throw ToolException("There is no script called '$name'. $hint")
        }
        if (Files.size(path) > MAX_BYTES) throw ToolException("The script '$name' is larger than ${MAX_BYTES / 1024} KB.")
        return String(Files.readAllBytes(path), Charsets.UTF_8)
    }

    /** Saves [code] as [name]. Returns whether a script with that name was replaced. */
    fun save(name: String, code: String): Boolean {
        val path = path(name)
        if (code.toByteArray().size > MAX_BYTES) throw ToolException("Scripts can be at most ${MAX_BYTES / 1024} KB.")
        Files.createDirectories(directory)
        val existed = Files.exists(path, LinkOption.NOFOLLOW_LINKS)
        val temporary = Files.createTempFile(directory, name, ".tmp")
        try {
            Files.write(temporary, code.toByteArray(Charsets.UTF_8))
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
        return existed
    }

    fun delete(name: String) {
        if (!Files.deleteIfExists(path(name))) throw ToolException("There is no script called '$name'.")
    }

    private fun path(name: String): Path {
        if (!NAME.matches(name) || RESERVED.matches(name)) {
            throw ToolException("Script names use lowercase letters, digits, '_' and '-', up to 64 characters. For example: chop_trees")
        }
        return directory.resolve(name + SUFFIX)
    }

    private companion object {
        const val SUFFIX = ".lua"
        const val MAX_BYTES = 256 * 1024
        val NAME = Regex("[a-z0-9_-]{1,64}")

        /** Device names on Windows, even with an extension. */
        val RESERVED = Regex("con|prn|aux|nul|com[0-9]|lpt[0-9]")
    }
}
