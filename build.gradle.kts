plugins {
    // this is necessary to avoid the plugins to be loaded multiple times
    // in each subproject's classloader
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidMultiplatformLibrary) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.kotlinJvm) apply false
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.ktlint) apply false
}

/**
 * Enforces the repo rules from AGENTS.md on hand-written UI code outside the design system:
 * no raw colours, no raw dp/sp, and no imports of sim internals.
 */
abstract class DesignRulesTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Internal
    abstract val rootDir: DirectoryProperty

    @TaskAction
    fun verify() {
        val rules =
            listOf(
                Regex("""\bColor\s*\(""") to "raw Color(...): use a palette Tone",
                Regex("""\bColor\.(Red|Green|Blue|Black|White|Gray|Yellow|Cyan|Magenta|DarkGray|LightGray)\b""") to "raw Color constant",
                Regex("""\b\d+(\.\d+)?\.(dp|sp)\b""") to "raw dp/sp: use LinkLost tokens",
                Regex("""import\s+dev\.linklost\.core\.sim\.""") to "UI must not import sim internals",
            )
        val root = rootDir.get().asFile
        val violations =
            sources.files.filter { it.extension == "kt" }.flatMap { file ->
                file.readLines().withIndex().flatMap { (i, line) ->
                    rules.filter { (re, _) -> re.containsMatchIn(line) }.map { (_, why) ->
                        "${file.relativeTo(root).invariantSeparatorsPath}:${i + 1}: $why\n    ${line.trim()}"
                    }
                }
            }
        if (violations.isNotEmpty()) throw GradleException("Design rule violations:\n" + violations.joinToString("\n"))
        logger.lifecycle("designRules: ${sources.files.size} files clean")
    }
}

tasks.register<DesignRulesTask>("designRules") {
    group = "verification"
    description = "No raw colours/dp/sp outside :designsystem; no sim-internal imports outside :core."
    rootDir.set(layout.projectDirectory)
    sources.from(
        fileTree("shared/src") { include("**/*.kt") },
        fileTree("desktopApp/src") { include("**/*.kt") },
        fileTree("webApp/src") { include("**/*.kt") },
        fileTree("androidApp/src") { include("**/*.kt") },
    )
}

subprojects {
    apply(plugin = "org.jlleitschuh.gradle.ktlint")
    extensions.configure<org.jlleitschuh.gradle.ktlint.KtlintExtension> {
        // Generated code (design tokens, Compose resource accessors) is not hand-written.
        filter { exclude { it.file.invariantSeparatorsPath.contains("/build/generated/") } }
    }
    // Observed: the build cache replayed a stale ktlint result after inputs changed.
    // Lint is cheap; never trust a cached verdict.
    tasks.matching { it.name.startsWith("runKtlint") }.configureEach {
        outputs.cacheIf { false }
    }
    // A hung test must fail loudly, not stall the build (an intermittent stall was observed once).
    tasks.withType<Test>().configureEach {
        timeout.set(java.time.Duration.ofMinutes(4))
        testLogging { events("failed", "skipped") }
    }
}
