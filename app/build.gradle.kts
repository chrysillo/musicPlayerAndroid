plugins {
    id("com.android.application")
}
android {
    namespace = "app.musicplayer"
    compileSdk = 37
    defaultConfig {
        applicationId = "app.musicplayer"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // The default file keeps @JavascriptInterface methods, which the page calls by name.
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // For everyday listening: the release build, signed with the debug key so it installs over the debug
        // one and keeps its data. Android runs a debug build's audio work several times slower.
        create("daily") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
dependencies {
    // Playback, the media session (notification, Bluetooth controls) and the browse tree Android Auto reads.
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-session:1.11.1")
    // Reading and writing tags and embedded artwork in MP3, FLAC and M4A files (LGPL).
    implementation("net.jthink:jaudiotagger:3.0.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

/**
 * Generates the app's colours from design/theme.json, the single source of truth. It holds several
 * themes, each with a dark set of tokens and, where it makes sense, a light one.
 * - assets/theme.css: CSS custom properties for each theme and mode, chosen by data-palette and data-theme on <html>
 * - assets/themes.js: the list of themes for the picker in Settings (name, whether it has a light set, swatch colours)
 * - res/values/colors.xml: the default theme's light_* and dark_* colours plus theme_* aliases (light)
 * - res/values-night/colors.xml: theme_* aliases (dark)
 */
abstract class GenerateThemeTask : DefaultTask() {
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val themeFile: RegularFileProperty
    @get:OutputDirectory abstract val assetsDir: DirectoryProperty
    @get:OutputDirectory abstract val resDir: DirectoryProperty

    @TaskAction
    fun generate() {
        @Suppress("UNCHECKED_CAST")
        val doc = groovy.json.JsonSlurper().parse(themeFile.get().asFile) as Map<String, Any>
        val defaultId = doc.getValue("default") as String
        @Suppress("UNCHECKED_CAST")
        val themes = doc.getValue("themes") as Map<String, Map<String, Any>>
        @Suppress("UNCHECKED_CAST")
        fun tokens(theme: Map<String, Any>, mode: String) = theme[mode] as Map<String, String>?
        require(defaultId in themes) { "The default theme must be one of the themes" }
        val keys = tokens(themes.getValue(defaultId), "dark")!!.keys
        themes.forEach { (id, t) ->
            require(id.matches(Regex("[a-z]{1,20}"))) { "Theme ids are 1 to 20 lower-case letters: $id" }
            val dark = requireNotNull(tokens(t, "dark")) { "Every theme needs a dark set: $id" }
            require(dark.keys == keys) { "$id dark must define the same tokens as the others" }
            tokens(t, "light")?.let { require(it.keys == keys) { "$id light must define the same tokens as the others" } }
        }
        // A theme without a light set shows its dark one in light mode too.
        fun set(t: Map<String, Any>, mode: String) = tokens(t, mode) ?: tokens(t, "dark")!!

        fun cssVars(tokens: Map<String, String>, indent: String) =
            tokens.entries.joinToString("\n") { (k, v) -> "$indent--$k: $v;" }
        fun xmlColor(name: String, value: String) = "    <color name=\"$name\">${value.uppercase()}</color>"
        fun write(file: java.io.File, text: String) { file.parentFile.mkdirs(); file.writeText(text) }
        val header = "Generated from design/theme.json by :app:generateTheme. Do not edit."
        val def = themes.getValue(defaultId)

        write(assetsDir.get().file("theme.css").asFile, buildString {
            appendLine("/* $header */")
            // Until the page sets data-palette and data-theme on <html>: the default theme, dark.
            appendLine(":root {\n  color-scheme: dark;\n${cssVars(set(def, "dark"), "  ")}\n}")
            themes.forEach { (id, t) ->
                listOf("dark", "light").forEach { mode ->
                    val scheme = if (tokens(t, mode) != null) mode else "dark"
                    appendLine(":root[data-palette=\"$id\"][data-theme=\"$mode\"] {\n  color-scheme: $scheme;\n${cssVars(set(t, mode), "  ")}\n}")
                }
            }
        })

        write(assetsDir.get().file("themes.js").asFile, buildString {
            appendLine("// $header")
            val list = themes.map { (id, t) ->
                mapOf(
                    "id" to id, "name" to t["name"], "light" to (tokens(t, "light") != null),
                    "dark" to set(t, "dark").filterKeys { it in setOf("bg", "acc", "acc2") },
                    "day" to set(t, "light").filterKeys { it in setOf("bg", "acc", "acc2") }
                )
            }
            appendLine("window.THEMES = " + groovy.json.JsonOutput.toJson(mapOf("default" to defaultId, "list" to list)) + ";")
        })

        val light = set(def, "light")
        val dark = set(def, "dark")
        val res = resDir.get().asFile
        write(res.resolve("values/colors.xml"), buildString {
            appendLine("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<!-- $header -->\n<resources>")
            light.forEach { (k, v) -> appendLine(xmlColor("light_$k", v)) }
            dark.forEach { (k, v) -> appendLine(xmlColor("dark_$k", v)) }
            light.keys.forEach { k -> appendLine("    <color name=\"theme_$k\">@color/light_$k</color>") }
            appendLine("</resources>")
        })
        write(res.resolve("values-night/colors.xml"), buildString {
            appendLine("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<!-- $header -->\n<resources>")
            dark.keys.forEach { k -> appendLine("    <color name=\"theme_$k\">@color/dark_$k</color>") }
            appendLine("</resources>")
        })
    }
}

val generateTheme = tasks.register<GenerateThemeTask>("generateTheme") {
    themeFile.set(rootProject.layout.projectDirectory.file("design/theme.json"))
}

androidComponents {
    // The same code as release, whose tests cover it.
    beforeVariants(selector().withBuildType("daily")) { it.hostTests.values.forEach { t -> t.enable = false } }
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(generateTheme, GenerateThemeTask::assetsDir)
        variant.sources.res?.addGeneratedSourceDirectory(generateTheme, GenerateThemeTask::resDir)
    }
}

/** Runs the pure page scripts' tests (app/src/test/js) with Node's built-in runner, when Node is installed. */
val jsTest = tasks.register("jsTest") {
    val dir = layout.projectDirectory.dir("src/test/js")
    inputs.dir(dir)
    inputs.dir(layout.projectDirectory.dir("src/main/assets/js"))
    doLast {
        val files = dir.asFile.listFiles { f -> f.name.endsWith(".test.js") }.orEmpty().sorted().map { it.path }
        val node = try {
            ProcessBuilder("node", "--version").start().waitFor() == 0
        } catch (e: java.io.IOException) { false }
        if (!node) { logger.warn("jsTest: node not found, skipping the JS tests"); return@doLast }
        val p = ProcessBuilder(listOf("node", "--test") + files).inheritIO().start()
        if (p.waitFor() != 0) throw GradleException("JS tests failed")
    }
}
tasks.matching { it.name == "test" }.configureEach { dependsOn(jsTest) }
