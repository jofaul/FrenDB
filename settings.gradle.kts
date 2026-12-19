pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    // Not FAIL_ON_PROJECT_REPOS: the Kotlin/Wasm toolchain adds repositories for Node.js and Binaryen.
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "FrenDB"

// The sync wire format, shared by the app and the server.
include(":syncProtocol")
// The sync server (Ktor + PostgreSQL).
include(":server")

// `-Pfrendb.serverOnly=true` builds just the server (used by server/Dockerfile), so no
// Android SDK, Node.js or Kotlin/Native toolchain is needed.
if (providers.gradleProperty("frendb.serverOnly").orNull != "true") {
    include(":shared")
    include(":androidApp")
    include(":sqliteWebWorker")
}
