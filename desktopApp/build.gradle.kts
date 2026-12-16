import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    // Hot Reload requires bytecode targeting Java 21 or earlier on JetBrains Runtime.
    jvmToolchain(21)
}

dependencies {
    implementation(project(":shared"))

    implementation(libs.compose.ui)
    implementation(libs.kotlinx.coroutinesSwing)
}

compose.desktop {
    application {
        mainClass = "dev.linklost.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "LinkLost"
            packageVersion = "1.0.0"
        }
    }
}

tasks.register<JavaExec>("screenshots") {
    group = "documentation"
    description = "Renders the console in every documented state into docs/screenshots."
    mainClass.set("dev.linklost.ScreenshotsKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
    args(
        rootProject.layout.projectDirectory
            .dir("docs/screenshots")
            .asFile.absolutePath,
        layout.buildDirectory
            .dir("screenshot-sheets")
            .get()
            .asFile.absolutePath,
        layout.buildDirectory
            .dir("visual-check")
            .get()
            .asFile.absolutePath,
    )
}

tasks.register<JavaExec>("redrawBench") {
    group = "verification"
    description = "Measures recompose + layout + draw cost per 10 Hz tick, offscreen."
    mainClass.set("dev.linklost.RedrawBenchKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
}
