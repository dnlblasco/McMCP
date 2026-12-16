// Packs the builds of several Minecraft versions into the single jar that is published.
//
//   ./gradlew -p bundle bundle -Ploader=neoforge -Pjars=<directory with the per-version jars> -PmodVersion=26.1
//   ./gradlew -p bundle bundle -Ploader=forge -Pfrom=1.17.1 -Pto=26.4 -PminJava=16 -Pjars=... -PmodVersion=26.1
//
// -Pfrom and -Pto pick a range of versions, named in the file name. -PminJava is the Java of the oldest of them.
//
// Forge and NeoForge cannot pick a nested mod by Minecraft version, so every build is moved into a package of its own,
// loses its @Mod annotation, and is started by a bootstrap class. A mixin config plugin applies only its mixins.
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.objectweb.asm.AnnotationVisitor
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import org.objectweb.asm.commons.ClassRemapper
import org.objectweb.asm.commons.Remapper

buildscript {
    repositories { mavenCentral() }
    dependencies { classpath("org.ow2.asm:asm-commons:9.9") }
}

plugins {
    java
}

repositories {
    mavenCentral()
}

val stubs by sourceSets.creating
// Forge for 1.8 to 1.12.2 has a different @Mod under the same name, so its bootstrap is compiled apart.
val stubsClassic by sourceSets.creating
val classic by sourceSets.creating
dependencies {
    "classicCompileOnly"(stubsClassic.output)
    "classicCompileOnly"(sourceSets.main.get().output)
    "stubsCompileOnly"("org.ow2.asm:asm-tree:9.9")
    compileOnly(stubs.output)
    compileOnly("org.ow2.asm:asm-tree:9.9")
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 8
    options.compilerArgs.add("-Xlint:-options")
}

val modVersion = (findProperty("modVersion") ?: "0.1.0").toString()
val loader = (findProperty("loader") ?: "neoforge").toString()
val from = findProperty("from")?.toString()
val to = findProperty("to")?.toString()
val javaVersion = (findProperty("minJava") ?: "17").toString().toInt()
// Class files count Java versions from 44.
val maxClassVersion = 44 + javaVersion

val root = "io/github/dnlblasco/mcmcp/"
val bundled = "${root}bundle/"

fun ZipOutputStream.add(name: String, bytes: ByteArray) {
    // A fixed time, so the same inputs give the same jar.
    putNextEntry(ZipEntry(name).apply { time = 315532800000L })
    write(bytes)
    closeEntry()
}

fun ZipFile.read(name: String): ByteArray = getInputStream(getEntry(name)).use { it.readBytes() }

fun relocate(name: String, id: String, libraries: String): String = when {
    !name.startsWith(root) -> name
    // Builds that shade exactly the same libraries share one copy of them.
    name.startsWith("${root}shadow/") -> "$bundled$libraries/" + name.removePrefix(root)
    // Nothing but mixins can be loaded from a mixin package, so they get one apart.
    name.startsWith("${root}mixin/") -> "${bundled}mixins/$id/" + name.removePrefix("${root}mixin/")
    else -> "$bundled$id/" + name.removePrefix(root)
}

fun relocateClass(bytes: ByteArray, id: String, libraries: String): ByteArray {
    val remapper = object : Remapper(Opcodes.ASM9) {
        override fun map(internalName: String): String = relocate(internalName, id, libraries)
        override fun mapValue(value: Any?): Any? =
            if (value == "/mcmcp-names.tsv") "/mcmcp-variants/$id/names.tsv" else super.mapValue(value)
    }
    val writer = ClassWriter(0)
    val relocated = ClassRemapper(writer, remapper)
    val visitor = object : ClassVisitor(Opcodes.ASM9, relocated) {
        override fun visit(version: Int, access: Int, name: String, signature: String?, superName: String?, interfaces: Array<out String>?) {
            // Mod loaders scan every class in the jar, also those of newer versions, so none may need a newer Java to be read.
            super.visit(minOf(version, maxClassVersion), access, name, signature, superName, interfaces)
        }

        override fun visitAnnotation(descriptor: String, visible: Boolean): AnnotationVisitor? =
            if (descriptor.endsWith("/fml/common/Mod;")) null else super.visitAnnotation(descriptor, visible)
    }
    ClassReader(bytes).accept(visitor, 0)
    return writer.toByteArray()
}

fun versionKey(version: String): String = version.split(".").joinToString(".") { it.padStart(3, '0') }

tasks.register("bundle") {
    dependsOn(tasks.classes, classic.classesTaskName)
    val jarsDir = file(findProperty("jars")?.toString() ?: "jars")
    val range = if (from != null && to != null) "$from-$to-" else ""
    val output = layout.buildDirectory.file("libs/mcmcp-$loader-$range$modVersion.jar")
    val lowest = from?.let(::versionKey)
    val highest = to?.let(::versionKey)
    val java = javaVersion
    val license = file("../LICENSE")
    val classes = sourceSets.main.get().output.classesDirs + classic.output.classesDirs
    val version = modVersion
    val target = loader
    inputs.dir(jarsDir)
    inputs.files(classes)
    inputs.file(license)
    inputs.property("version", version)
    inputs.property("loader", target)
    inputs.property("java", java)
    inputs.property("range", range)
    outputs.file(output)
    doLast {
        val pattern = Regex("""mcmcp-$target-(.+)-[0-9.]+\.jar""")
        val builds = jarsDir.listFiles()!!
            .mapNotNull { file -> pattern.matchEntire(file.name)?.let { it.groupValues[1] to file } }
            .filter { (lowest == null || versionKey(it.first) >= lowest) && (highest == null || versionKey(it.first) <= highest) }
            .sortedBy { versionKey(it.first) }
        check(builds.isNotEmpty()) { "No $target jars in $jarsDir" }
        val entries = sortedMapOf<String, ByteArray>()
        val variants = StringBuilder()
        val refmaps = mutableListOf<String>()
        fun shared(name: String, bytes: ByteArray) {
            val previous = entries.put(name, bytes)
            check(previous == null || previous.contentEquals(bytes)) { "$name differs between builds" }
        }
        val librarySets = mutableListOf<String>()
        builds.forEachIndexed { index, (minecraft, build) ->
            val id = "v${index + 1}"
            val contents = ZipFile(build).use { zip ->
                zip.entries().asSequence().filter { it.name.startsWith("${root}shadow/") && !it.isDirectory }
                    .map { "${it.name}:${it.crc}" }.sorted().joinToString()
            }
            if (contents !in librarySets) librarySets += contents
            val libraries = "s${librarySets.indexOf(contents) + 1}"
            variants.appendLine("version.$minecraft=$id")
            ZipFile(build).use { zip ->
                val present = zip.entries().asSequence().map { it.name }.toSet()
                check(present.any { it.startsWith("${root}platform/") && it.endsWith("Entrypoint.class") }) { "${build.name} has no entrypoint class" }
                if ("mcmcp.mixins.json" !in present) variants.appendLine("mixins.$id=")
                for (entry in zip.entries()) {
                    val name = entry.name
                    when {
                        entry.isDirectory || name == "LICENSE" || name == "pack.mcmeta" -> {}
                        name == "META-INF/MANIFEST.MF" || name.endsWith(".kotlin_module") || name.endsWith("mods.toml") -> {}
                        name == "mcmcp.mixins.json" -> {
                            val config = JsonSlurper().parse(zip.read(name), "UTF-8") as Map<*, *>
                            variants.appendLine("mixins.$id=" + (config["client"] as List<*>).filter { "${root}mixin/$it.class" in present }.joinToString(","))
                        }
                        name == "mcmcp.refmap.json" -> refmaps += String(zip.read(name)).replace("${root}mixin/", "${bundled}mixins/$id/")
                        name == "mcmcp-names.tsv" -> entries["mcmcp-variants/$id/names.tsv"] = zip.read(name)
                        name.startsWith(root) && name.endsWith(".class") ->
                            entries[relocate(name.removeSuffix(".class"), id, libraries) + ".class"] = relocateClass(zip.read(name), id, libraries)
                        name.startsWith(root) -> entries[relocate(name, id, libraries)] = zip.read(name)
                        name.endsWith(".class") -> error("$name in ${build.name} is outside $root")
                        name.startsWith("assets/") || name.startsWith("META-INF/jarjar/") -> shared(name, zip.read(name))
                        // Anything else is left over from the tools that made the build.
                        else -> {}
                    }
                }
            }
        }
        val versions = builds.map { it.first }
        // Before 1.13 there is no mods.toml, and no mixins either.
        val isClassic = versionKey(versions.last()) < versionKey("1.13")
        classes.forEach { dir ->
            dir.walkTopDown().filter { it.isFile }.forEach {
                val name = it.relativeTo(dir).invariantSeparatorsPath
                val wanted = if (isClassic) name.endsWith("/Variants.class") || "/ClassicForgeBootstrap" in name else "/ClassicForgeBootstrap" !in name
                if (wanted) entries[name] = it.readBytes()
            }
        }
        entries["mcmcp-variants.properties"] = variants.toString().toByteArray()
        entries["LICENSE"] = license.readBytes()
        // Older versions warn about a mod without one. The range covers every version of the game.
        if (!isClassic) entries["pack.mcmeta"] = """{"pack":{"description":"McMCP","pack_format":15,"supported_formats":[1,999],"min_format":1,"max_format":999}}""".toByteArray()
        if (refmaps.isNotEmpty()) {
            // Every entry is keyed by the name of a mixin class, which is different in each build.
            val mappings = sortedMapOf<String, Any?>()
            val data = sortedMapOf<String, MutableMap<String, Any?>>()
            for (refmap in refmaps) {
                val parsed = JsonSlurper().parseText(refmap) as Map<*, *>
                (parsed["mappings"] as? Map<*, *>)?.forEach { (key, value) -> mappings[key as String] = value }
                (parsed["data"] as? Map<*, *>)?.forEach { (environment, classes) ->
                    val merged = data.getOrPut(environment as String) { sortedMapOf() }
                    (classes as Map<*, *>).forEach { (key, value) -> merged[key as String] = value }
                }
            }
            entries["mcmcp.refmap.json"] = JsonOutput.toJson(mapOf("mappings" to mappings, "data" to data)).toByteArray()
        }
        val refmapLine = if (refmaps.isEmpty()) "" else "\n  \"refmap\": \"mcmcp.refmap.json\","
        if (!isClassic) entries["mcmcp.mixins.json"] = """
            {
              "required": true,$refmapLine
              "package": "io.github.dnlblasco.mcmcp.bundle.mixins",
              "plugin": "io.github.dnlblasco.mcmcp.bundle.MixinPlugin",
              "compatibilityLevel": "JAVA_$java",
              "injectors": {
                "defaultRequire": 1
              }
            }
        """.trimIndent().toByteArray()
        fun toml(versions: List<String>) = """
            modLoader = "javafml"
            loaderVersion = "[0,)"
            license = "MIT"
            clientSideOnly = true

            [[mods]]
            modId = "mcmcp"
            version = "$version"
            displayName = "McMCP"
            description = "An MCP server inside Minecraft, so an assistant can play, build and use the game."

            [[mixins]]
            config = "mcmcp.mixins.json"

            [[dependencies.mcmcp]]
            modId = "minecraft"
            mandatory = true
            type = "required"
            versionRange = "[${versions.first()},${versions.last()}]"
            ordering = "NONE"
            side = "CLIENT"
        """.trimIndent().toByteArray()
        if (isClassic) {
            entries["mcmod.info"] = """[{"modid": "mcmcp", "name": "McMCP", "version": "$version", "description": "An MCP server inside Minecraft, so an assistant can play, build and use the game.", "authorList": ["dnlblasco"]}]""".toByteArray()
        } else if (target == "neoforge") {
            // NeoForge renamed the file in 20.5, and reads the old one before that.
            val (old, new) = versions.partition { versionKey(it) < versionKey("1.20.5") }
            if (old.isNotEmpty()) entries["META-INF/mods.toml"] = toml(old)
            if (new.isNotEmpty()) entries["META-INF/neoforge.mods.toml"] = toml(new)
        } else {
            entries["META-INF/mods.toml"] = toml(versions)
        }
        val file = output.get().asFile
        file.parentFile.mkdirs()
        ZipOutputStream(file.outputStream()).use { out ->
            val mixinLine = if (isClassic) "" else "MixinConfigs: mcmcp.mixins.json\r\n"
            out.add("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\n$mixinLine\r\n".toByteArray())
            for ((name, bytes) in entries) out.add(name, bytes)
        }
        println("${builds.size} builds -> ${file.name}, ${file.length() / 1024} KiB")
    }
}
