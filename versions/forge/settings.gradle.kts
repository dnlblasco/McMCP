plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "mcmcp-forge"

// With the official names, Forge 32 does not compile: two methods of Minecraft get names that clash with other ones.
// They are renamed in the mappings before ForgeGradle uses them. On a clean machine the mappings only exist after a
// first, failing, setup.
if (providers.gradleProperty("mc").orNull == "1.16.1" && !providers.gradleProperty("primingMappings").isPresent) {
    val configs = gradle.gradleUserHomeDir.resolve("caches/minecraftforge/forgegradle/mavenizer/caches/mcp/de/oceanlabs/mcp/mcp_config")
    fun mappings() = configs.listFiles().orEmpty()
        .filter { it.name.startsWith("1.16.1-") }
        .map { it.resolve("data/mapings/official/1.16.1/official.zip") }
        .firstOrNull { it.isFile }
    if (mappings() == null) {
        val windows = System.getProperty("os.name").startsWith("Windows")
        val wrapper = rootDir.resolve(if (windows) "../../gradlew.bat" else "../../gradlew").normalize()
        val launcher = if (windows) listOf("cmd", "/c", wrapper.path) else listOf("sh", wrapper.path)
        ProcessBuilder(launcher + listOf("-p", rootDir.path, "help", "-Pmc=1.16.1", "-PprimingMappings", "--project-cache-dir", rootDir.resolve("build/priming").path))
            .inheritIO()
            .start()
            .waitFor()
    }
    val file = mappings() ?: error("ForgeGradle did not produce the official mappings for 1.16.1")
    val renames = mapOf("func_238483_d_,getHeight," to "func_238483_d_,getHeightValue,", "func_226283_e_,getY," to "func_226283_e_,getYScaled,")
    val entries = java.util.zip.ZipFile(file).use { zip ->
        zip.entries().toList().map { it.name to zip.getInputStream(it).readBytes().toString(Charsets.UTF_8) }
    }
    val patched = entries.map { (name, text) -> name to renames.entries.fold(text) { result, (from, to) -> result.replace(from, to) } }
    if (patched != entries) {
        java.util.zip.ZipOutputStream(file.outputStream()).use { zip ->
            for ((name, text) in patched) {
                zip.putNextEntry(java.util.zip.ZipEntry(name).apply { time = 0 })
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
    }
}
