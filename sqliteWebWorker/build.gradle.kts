import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

// Packages the SQLite WASM web worker (worker/worker.js) as a local npm module, so the
// web app's webpack build bundles it. Room's WebWorkerSQLiteDriver talks to it.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser()
        useEsModules()
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.sqlite.web)
            implementation(npm("sqlite-wasm-worker", layout.projectDirectory.dir("worker").asFile))
        }
    }
}
