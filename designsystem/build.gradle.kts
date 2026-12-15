import groovy.json.JsonSlurper
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

/**
 * Generates `GeneratedTokens.kt` from design-tokens/tokens.json. Hand-written Kotlin declares
 * the shapes (Palette, Spacing, ...); this task only fills in values, so a token added to the
 * JSON without a matching field fails compilation instead of being silently ignored.
 */
abstract class GenerateTokensTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val tokensFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        @Suppress("UNCHECKED_CAST")
        val root = JsonSlurper().parse(tokensFile.get().asFile) as Map<String, Any?>

        fun section(name: String): Map<String, Any?> {
            @Suppress("UNCHECKED_CAST")
            return root[name] as? Map<String, Any?> ?: throw GradleException("tokens.json: missing \"$name\"")
        }

        fun sub(
            map: Map<String, Any?>,
            key: String,
        ): Map<String, Any?> {
            @Suppress("UNCHECKED_CAST")
            return map[key] as? Map<String, Any?> ?: throw GradleException("tokens.json: missing \"$key\"")
        }

        fun color(hex: Any?): String {
            val s = hex as? String ?: throw GradleException("tokens.json: colour must be a string, got $hex")
            if (!Regex("#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?").matches(s)) {
                throw GradleException("tokens.json: bad colour \"$s\" (use #RRGGBB or #RRGGBBAA)")
            }
            // Compose wants alpha first; the file keeps the CSS and Figma order, alpha last.
            val hexDigits = s.substring(1).uppercase()
            val alpha = hexDigits.drop(6).ifEmpty { "FF" }
            return "Color(0x$alpha${hexDigits.take(6)})"
        }

        fun number(v: Any?): String = (v as? Number)?.toString() ?: throw GradleException("tokens.json: expected a number, got $v")

        fun args(
            map: Map<String, Any?>,
            render: (Any?) -> String,
        ): String = map.entries.joinToString(",\n") { (k, v) -> "            $k = ${render(v)}" }

        val colors = section("color")
        val type = section("type")
        val density = section("density")
        val out = StringBuilder()
        out.appendLine("// GENERATED from design-tokens/tokens.json by :designsystem:generateTokens. Do not edit.")
        out.appendLine("package dev.linklost.designsystem.generated")
        out.appendLine()
        out.appendLine("import androidx.compose.ui.graphics.Color")
        out.appendLine("import androidx.compose.ui.unit.dp")
        out.appendLine("import androidx.compose.ui.unit.sp")
        out.appendLine("import dev.linklost.designsystem.DensityTokens")
        out.appendLine("import dev.linklost.designsystem.LayoutTokens")
        out.appendLine("import dev.linklost.designsystem.Palette")
        out.appendLine("import dev.linklost.designsystem.Radii")
        out.appendLine("import dev.linklost.designsystem.Spacing")
        out.appendLine("import dev.linklost.designsystem.Strokes")
        out.appendLine("import dev.linklost.designsystem.TypeScale")
        out.appendLine("import dev.linklost.designsystem.TypeSize")
        out.appendLine()
        out.appendLine("internal object GeneratedTokens {")
        for (theme in listOf("day", "night")) {
            out.appendLine("    val $theme =\n        Palette(\n${args(sub(colors, theme), ::color)},\n        )")
        }
        out.appendLine("    val spacing =\n        Spacing(\n${args(section("space")) { "${number(it)}.dp" }},\n        )")
        out.appendLine("    val strokes =\n        Strokes(\n${args(section("stroke")) { "${number(it)}.dp" }},\n        )")
        out.appendLine("    val radii =\n        Radii(\n${args(section("radius")) { "${number(it)}.dp" }},\n        )")
        out.appendLine("    val layout =\n        LayoutTokens(\n${args(section("layout")) { "${number(it)}.dp" }},\n        )")
        val typeArgs =
            args(type) {
                @Suppress("UNCHECKED_CAST")
                val t = it as Map<String, Any?>
                "TypeSize(size = ${number(t["size"])}.sp, lineHeight = ${number(t["lineHeight"])}.sp)"
            }
        out.appendLine("    val typeScale =\n        TypeScale(\n$typeArgs,\n        )")
        for (mode in listOf("glove", "desktop")) {
            out.appendLine("    val $mode =\n        DensityTokens(\n${args(sub(density, mode)) { "${number(it)}.dp" }},\n        )")
        }
        out.appendLine("}")

        val file = outputDir.get().file("dev/linklost/designsystem/generated/GeneratedTokens.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(out.toString())
    }
}

val generateTokens =
    tasks.register<GenerateTokensTask>("generateTokens") {
        tokensFile.set(rootProject.layout.projectDirectory.file("design-tokens/tokens.json"))
        outputDir.set(layout.buildDirectory.dir("generated/tokens/kotlin"))
    }

kotlin {
    jvmToolchain(21)

    jvm()

    android {
        namespace = "dev.linklost.designsystem"
        compileSdk {
            version =
                release(
                    libs.versions.android.compileSdk
                        .get()
                        .toInt(),
                ) {
                    minorApiLevel =
                        libs.versions.android.compileSdkMinor
                            .get()
                            .toInt()
                }
        }
        minSdk =
            libs.versions.android.minSdk
                .get()
                .toInt()
        compilerOptions {
            jvmTarget = JvmTarget.JVM_11
        }
        androidResources {
            enable = true
        }
    }

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser()
    }

    sourceSets {
        commonMain {
            kotlin.srcDir(generateTokens.map { it.outputDir })
            dependencies {
                api(project(":core"))
                api(libs.compose.runtime)
                api(libs.compose.foundation)
                api(libs.compose.ui)
                implementation(libs.compose.components.resources)
            }
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
        jvmTest.dependencies {
            implementation(libs.compose.uiTest)
        }
    }
}

compose.resources {
    packageOfResClass = "dev.linklost.designsystem.resources"
    publicResClass = false
}
