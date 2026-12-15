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
 * Enforces the repo rules from AGENTS.md. Hand-written UI code outside the design system: no raw colours, dp, sp or
 * density-scaled pixels, no text styles of its own, no clickables that skip the 56 dp target, no modals, no "success" copy,
 * no imports of sim internals. The design system itself: clickables only in Primitives.kt (where the target size is
 * enforced) and no modals. Plus the token floors: text at least 12, glove targets at least 56, radius at most 4.
 */
abstract class DesignRulesTask : DefaultTask() {
    /** Hand-written UI outside :designsystem. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val uiSources: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val designSystemSources: ConfigurableFileCollection

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val tokensFile: RegularFileProperty

    @get:Internal
    abstract val rootDir: DirectoryProperty

    private class Rule(
        val pattern: Regex,
        val why: String,
        /** Rules about what the screen says apply to shipped code only, not to tests that assert the absence. */
        val shippedOnly: Boolean = false,
    )

    private val modal =
        Regex("""\b(AlertDialog|Dialog|Popup|ModalBottomSheet|ModalDrawerSheet|DropdownMenu|Snackbar)\s*\(|import\s+androidx\.compose\.material""")
    private val clickable = Regex("""\.(clickable|combinedClickable|selectable|toggleable)\s*[({]""")

    private val uiRules =
        listOf(
            Rule(Regex("""\bColor\s*\("""), "raw Color(...): use a palette Tone"),
            Rule(
                Regex("""\bColor\.(Red|Green|Blue|Black|White|Gray|Yellow|Cyan|Magenta|DarkGray|LightGray)\b"""),
                "raw Color constant",
            ),
            Rule(Regex("""\b\d+(\.\d+)?\.(dp|sp)\b"""), "raw dp/sp: use LinkLost tokens"),
            Rule(Regex("""\b\d+(\.\d+)?f?\s*\*\s*density\b(?!\.)|\bdensity\s*\*\s*\d"""), "raw dp as density-scaled pixels: use a LinkLost token"),
            Rule(Regex("""\bfontSize\s*=|\bTextStyle\s*\("""), "text style of its own: use a TextRole (the floor is 12 sp)"),
            Rule(Regex("""import\s+dev\.linklost\.core\.sim\."""), "UI must not import sim internals"),
            Rule(clickable, "clickable outside the design system: use Modifier.interactive (56 dp target, focus ring)"),
            Rule(modal, "modal UI: decisions go into the decision queue beside the map"),
            Rule(
                Regex("""\"[^\"]*\b(success|successful|succeeded|completed?|done|delivered|executed)\b[^\"]*\"""", RegexOption.IGNORE_CASE),
                "success wording: nothing succeeded until the drone Acknowledged",
                shippedOnly = true,
            ),
        )

    private val designSystemRules =
        listOf(
            Rule(modal, "modal UI: decisions go into the decision queue beside the map"),
            Rule(
                Regex("""\"[^\"]*\b(success|successful|succeeded|completed?|done|delivered|executed)\b[^\"]*\"""", RegexOption.IGNORE_CASE),
                "success wording: nothing succeeded until the drone Acknowledged",
                shippedOnly = true,
            ),
        )

    private fun scan(
        files: Set<File>,
        rules: List<Rule>,
        root: File,
    ): List<String> =
        files.filter { it.extension == "kt" }.flatMap { file ->
            val path = file.relativeTo(root).invariantSeparatorsPath
            val shipped = !path.contains("Test/") && !path.contains("/test/")
            file.readLines().withIndex().flatMap { (i, line) ->
                val code = line.trim()
                if (code.startsWith("//") || code.startsWith("*") || code.startsWith("/*")) return@flatMap emptyList()
                rules.filter { (shipped || !it.shippedOnly) && it.pattern.containsMatchIn(line) }.map {
                    "$path:${i + 1}: ${it.why}\n    $code"
                }
            }
        }

    @TaskAction
    fun verify() {
        val root = rootDir.get().asFile
        val violations = mutableListOf<String>()
        violations += scan(uiSources.files, uiRules, root)
        violations += scan(designSystemSources.files, designSystemRules, root)
        // Clickables in the design system: only Primitives.kt, where Modifier.interactive sets the minimum target.
        violations +=
            scan(designSystemSources.files.filter { it.name != "Primitives.kt" }.toSet(), listOf(Rule(clickable, "clickable outside Modifier.interactive")), root)
        val primitives = designSystemSources.files.single { it.name == "Primitives.kt" }.readText()
        if (!primitives.contains("defaultMinSize(minWidth = target, minHeight = target)")) {
            violations += "designsystem/Primitives.kt: Modifier.interactive no longer enforces the minimum target size"
        }

        @Suppress("UNCHECKED_CAST")
        val tokens = groovy.json.JsonSlurper().parse(tokensFile.get().asFile) as Map<String, Any?>

        fun number(vararg path: String): Double {
            var node: Any? = tokens
            for (key in path) node = (node as Map<*, *>)[key] ?: throw GradleException("tokens.json: missing ${path.joinToString(".")}")
            return (node as Number).toDouble()
        }
        for (name in listOf("small", "label", "body", "value", "title", "focal")) {
            if (number("type", name, "size") < 12) violations += "tokens.json: type.$name.size is under 12"
        }
        if (number("density", "glove", "minTarget") < 56) violations += "tokens.json: density.glove.minTarget is under 56"
        if (number("density", "desktop", "minTarget") < 32) violations += "tokens.json: density.desktop.minTarget is under 32"
        if (number("radius", "md") > 4) violations += "tokens.json: radius.md is over 4"
        if (violations.isNotEmpty()) throw GradleException("Design rule violations:\n" + violations.joinToString("\n"))
        logger.lifecycle("designRules: ${uiSources.files.size} UI files and ${designSystemSources.files.size} design system files clean")
    }
}

tasks.register<DesignRulesTask>("designRules") {
    group = "verification"
    description = "AGENTS.md rules: tokens only outside :designsystem, no sim internals, glove targets, text floor, no modals, no success copy."
    rootDir.set(layout.projectDirectory)
    tokensFile.set(layout.projectDirectory.file("design-tokens/tokens.json"))
    uiSources.from(
        fileTree("shared/src") { include("**/*.kt") },
        fileTree("desktopApp/src") { include("**/*.kt") },
        fileTree("webApp/src") { include("**/*.kt") },
        fileTree("androidApp/src") { include("**/*.kt") },
    )
    designSystemSources.from(fileTree("designsystem/src") { include("**/*.kt") })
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
