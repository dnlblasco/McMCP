package io.github.dnlblasco.mcmcp.builder

import io.github.dnlblasco.mcmcp.protocol.ToolException
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.stream.Collectors
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Sponge `.schem` files (versions 2 and 3 to read, 3 to write) stored in [directory]. Block entities are not included. */
class Schematics(private val directory: Path, private val dataVersion: () -> Int) {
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

    fun export(name: String, source: BlockSource, box: Box): Int {
        val path = path(name)
        if (box.volume > MAX_VOLUME) throw ToolException("The region has ${box.volume} blocks, the most a schematic can have is $MAX_VOLUME.")
        val palette = LinkedHashMap<String, Int>()
        val data = ByteArrayOutputStream()
        var blocks = 0
        // Iteration order is y, then z, then x, which is the order of the format.
        box.forEach { pos ->
            val block = source.get(pos)
            if (!block.isAir) blocks++
            var index = palette.getOrPut(block.toString()) { palette.size }
            while (index and 0x7F.inv() != 0) {
                data.write(index and 0x7F or 0x80)
                index = index ushr 7
            }
            data.write(index)
        }

        Files.createDirectories(directory)
        val temporary = Files.createTempFile(directory, name, ".tmp")
        try {
            DataOutputStream(GZIPOutputStream(Files.newOutputStream(temporary)).buffered()).use { out ->
                fun header(type: Int, key: String) {
                    out.writeByte(type)
                    out.writeUTF(key)
                }
                header(COMPOUND, "")
                header(COMPOUND, "Schematic")
                header(INT, "Version")
                out.writeInt(3)
                header(INT, "DataVersion")
                out.writeInt(dataVersion())
                header(SHORT, "Width")
                out.writeShort(box.max.x - box.min.x + 1)
                header(SHORT, "Height")
                out.writeShort(box.max.y - box.min.y + 1)
                header(SHORT, "Length")
                out.writeShort(box.max.z - box.min.z + 1)
                header(COMPOUND, "Blocks")
                header(COMPOUND, "Palette")
                palette.forEach { (key, index) ->
                    header(INT, key)
                    out.writeInt(index)
                }
                out.writeByte(END)
                header(BYTE_ARRAY, "Data")
                out.writeInt(data.size())
                data.writeTo(out)
                out.writeByte(END)
                out.writeByte(END)
                out.writeByte(END)
            }
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
        return blocks
    }

    /** The blocks of the schematic [name], placed with its lowest north-west corner at [at]. */
    fun read(name: String, at: Pos, includeAir: Boolean): Map<Pos, BlockSpec> {
        val path = path(name)
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            val saved = names()
            throw ToolException("There is no schematic called '$name'. " + if (saved.isEmpty()) "Put .schem files in $directory." else "Available: ${saved.joinToString()}.")
        }
        val root = try {
            DataInputStream(GZIPInputStream(Files.newInputStream(path)).buffered()).use { input ->
                if (input.readByte().toInt() != COMPOUND) throw IOException("not a compound")
                input.readUTF()
                compound(input, 0)
            }
        } catch (e: IOException) {
            throw ToolException("'$name' could not be read as a .schem file.")
        }
        val body = root["Schematic"] as? Map<*, *> ?: root
        val blocks = body["Blocks"] as? Map<*, *>
        val palette = (blocks?.get("Palette") ?: body["Palette"]) as? Map<*, *>
        val data = (blocks?.get("Data") ?: body["BlockData"]) as? ByteArray
        val width = (body["Width"] as? Short)?.toInt()?.and(0xFFFF)
        val height = (body["Height"] as? Short)?.toInt()?.and(0xFFFF)
        val length = (body["Length"] as? Short)?.toInt()?.and(0xFFFF)
        if (palette == null || data == null || width == null || height == null || length == null) {
            throw ToolException("'$name' is not a Sponge schematic (version 2 or 3).")
        }
        val volume = width.toLong() * height * length
        if (volume > MAX_VOLUME) throw ToolException("'$name' has $volume blocks, the most that can be imported is $MAX_VOLUME.")
        val kinds = palette.entries.associate { (key, index) -> index as Int to BlockSpec.parse(key as String) }

        val result = LinkedHashMap<Pos, BlockSpec>()
        var offset = 0
        for (cell in 0 until volume.toInt()) {
            var index = 0
            var shift = 0
            do {
                if (offset >= data.size || shift > 28) throw ToolException("'$name' is truncated or corrupt.")
                val byte = data[offset++].toInt()
                index = index or (byte and 0x7F shl shift)
                shift += 7
            } while (byte and 0x80 != 0)
            val block = kinds[index] ?: throw ToolException("'$name' refers to a block that is not in its palette.")
            if (block.isAir && !includeAir) continue
            result[at + Pos(cell % width, cell / (width * length), cell / width % length)] = block
        }
        return result
    }

    private fun compound(input: DataInputStream, depth: Int): Map<String, Any?> {
        val result = HashMap<String, Any?>()
        while (true) {
            val type = input.readByte().toInt()
            if (type == END) return result
            val key = input.readUTF()
            result[key] = value(input, type, depth + 1)
        }
    }

    private fun value(input: DataInputStream, type: Int, depth: Int): Any? {
        if (depth > 64) throw IOException("nested too deeply")
        fun length(): Int = input.readInt().also { if (it < 0 || it > MAX_BYTES) throw IOException("bad length") }
        return when (type) {
            BYTE -> input.readByte()
            SHORT -> input.readShort()
            INT -> input.readInt()
            4 -> input.readLong()
            5 -> input.readFloat()
            6 -> input.readDouble()
            BYTE_ARRAY -> ByteArray(length()).also(input::readFully)
            8 -> input.readUTF()
            9 -> {
                val element = input.readByte().toInt()
                val size = length()
                List(if (element == END) 0 else size) { value(input, element, depth + 1) }
            }
            COMPOUND -> compound(input, depth)
            11 -> IntArray(length()) { input.readInt() }
            12 -> LongArray(length()) { input.readLong() }
            else -> throw IOException("unknown tag $type")
        }
    }

    private fun path(name: String): Path {
        if (!NAME.matches(name) || RESERVED.matches(name)) {
            throw ToolException("Schematic names use lowercase letters, digits, '_' and '-', up to 64 characters. For example: stone_tower")
        }
        return directory.resolve(name + SUFFIX)
    }

    private companion object {
        const val SUFFIX = ".schem"
        const val MAX_VOLUME = 8_000_000L
        const val MAX_BYTES = 64 * 1024 * 1024
        const val END = 0
        const val BYTE = 1
        const val SHORT = 2
        const val INT = 3
        const val BYTE_ARRAY = 7
        const val COMPOUND = 10
        val NAME = Regex("[a-z0-9_-]{1,64}")
        val RESERVED = Regex("con|prn|aux|nul|com[0-9]|lpt[0-9]")
    }
}
