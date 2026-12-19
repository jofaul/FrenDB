import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The sync wire format: plain @Serializable types shared by the app (:shared) and the
// server (:server), so both sides agree on the JSON at compile time.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlinx.serialization)
}

/** Set by server/Dockerfile: only the JVM target is needed to build the server. */
val serverOnly = providers.gradleProperty("frendb.serverOnly").orNull == "true"

kotlin {
    // Android (in :shared) consumes the JVM variant.
    jvm {
        compilerOptions {
            jvmTarget = JvmTarget.JVM_17
        }
    }

    if (!serverOnly) {
        @OptIn(ExperimentalWasmDsl::class)
        wasmJs {
            browser()
        }
        iosArm64()
        iosSimulatorArm64()
    }

    compilerOptions {
        optIn.add("kotlin.uuid.ExperimentalUuidApi")
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.serialization.json)
            api(libs.kotlinx.datetime)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}
