plugins {
    // this is necessary to avoid the plugins to be loaded multiple times
    // in each subproject's classloader
    // Android plugins (androidApplication, androidMultiplatformLibrary) return on day 3.
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.kotlinJvm) apply false
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.ktlint) apply false
}

subprojects {
    apply(plugin = "org.jlleitschuh.gradle.ktlint")
    // Observed: the build cache replayed a stale ktlint result after inputs changed.
    // Lint is cheap; never trust a cached verdict.
    tasks.matching { it.name.startsWith("runKtlint") }.configureEach {
        outputs.cacheIf { false }
    }
}
