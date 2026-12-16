// Packs the Fabric builds of every Minecraft version into the single jar that is published.
//
//   ./gradlew -p fabric/bundle bundle -Pjars=<directory with the per-version jars> -PmodVersion=26.1
//
// Each build is nested as the mod "mcmcp-impl" and keeps its own dependency on `minecraft`, so Fabric Loader loads
// the one that matches the game. Libraries that every build nests are stored once, in the outer jar.
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

val modVersion = (findProperty("modVersion") ?: "0.1.0").toString()

fun ZipOutputStream.add(name: String, bytes: ByteArray) {
    // A fixed time, so the same inputs give the same jar.
    putNextEntry(ZipEntry(name).apply { time = 315532800000L })
    write(bytes)
    closeEntry()
}

fun ZipFile.read(name: String): ByteArray = getInputStream(getEntry(name)).use { it.readBytes() }

tasks.register("bundle") {
    val jarsDir = file(findProperty("jars")?.toString() ?: "jars")
    val output = layout.buildDirectory.file("libs/mcmcp-fabric-$modVersion.jar")
    val license = file("../../LICENSE")
    val version = modVersion
    inputs.dir(jarsDir)
    inputs.file(license)
    inputs.property("version", version)
    outputs.file(output)
    doLast {
        val builds = jarsDir.listFiles()!!.filter { it.name.startsWith("mcmcp-fabric-") && it.extension == "jar" }.sortedBy { it.name }
        check(builds.isNotEmpty()) { "No Fabric jars in $jarsDir" }
        val libraries = sortedMapOf<String, ByteArray>()
        val variants = builds.mapIndexed { index, build ->
            ZipFile(build).use { zip ->
                @Suppress("UNCHECKED_CAST")
                val mod = (JsonSlurper().parse(zip.read("fabric.mod.json"), "UTF-8") as Map<String, Any?>).toMutableMap()
                check(zip.getEntry("io/github/dnlblasco/mcmcp/platform/FabricEntrypoint.class") != null) { "${build.name} has no entrypoint class" }
                mod.remove("jars")
                mod["id"] = "mcmcp-impl"
                // Two nested mods with the same id and version would be taken for the same mod.
                mod["version"] = "$version.${index + 1}"
                mod["name"] = "McMCP (implementation)"
                mod["custom"] = mapOf("modmenu" to mapOf("parent" to "mcmcp", "badges" to listOf("library")))
                val bytes = ByteArrayOutputStream()
                ZipOutputStream(bytes).use { out ->
                    for (entry in zip.entries()) {
                        when {
                            entry.isDirectory || entry.name == "LICENSE" -> {}
                            entry.name.startsWith("META-INF/jars/") -> {
                                val library = zip.read(entry.name)
                                val previous = libraries.put(entry.name, library)
                                check(previous == null || previous.contentEquals(library)) { "${entry.name} differs between builds" }
                            }
                            entry.name == "fabric.mod.json" -> out.add(entry.name, JsonOutput.toJson(mod).toByteArray())
                            else -> out.add(entry.name, zip.read(entry.name))
                        }
                    }
                }
                "META-INF/jars/${build.name}" to bytes.toByteArray()
            }
        }
        val mod = mapOf(
            "schemaVersion" to 1,
            "id" to "mcmcp",
            "version" to version,
            "name" to "McMCP",
            "description" to "Control the Minecraft client over MCP.",
            "authors" to listOf("dnlblasco"),
            "contact" to mapOf("sources" to "https://github.com/dnlblasco/McMCP"),
            "license" to "MIT",
            "environment" to "client",
            "jars" to (libraries.keys + variants.map { it.first }).map { mapOf("file" to it) },
            "depends" to mapOf("fabricloader" to ">=0.16.0", "mcmcp-impl" to "*"),
        )
        val file = output.get().asFile
        file.parentFile.mkdirs()
        ZipOutputStream(file.outputStream()).use { out ->
            out.add("fabric.mod.json", JsonOutput.prettyPrint(JsonOutput.toJson(mod)).toByteArray())
            out.add("LICENSE", license.readBytes())
            for ((name, bytes) in libraries) out.add(name, bytes)
            for ((name, bytes) in variants) out.add(name, bytes)
        }
        println("${builds.size} builds -> ${file.name}, ${file.length() / 1024} KiB")
    }
}
