import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

// Pure domain: contracts (Epistemic, commands), the deterministic sim and the console facade.
// No Compose, no platform APIs. Sim internals are `internal`, so UI modules cannot import them.
plugins {
    alias(libs.plugins.kotlinMultiplatform)
}

kotlin {
    jvmToolchain(21)

    jvm()

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser()
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
