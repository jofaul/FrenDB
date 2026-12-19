import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The FrenDB sync server: Ktor + PostgreSQL. See the README's "Sync" section.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlinx.serialization)
    application
    `java-test-fixtures`
}

// Builds with whatever JDK runs Gradle (17+); the bytecode targets Java 17.
kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
        optIn.addAll("kotlin.uuid.ExperimentalUuidApi", "kotlin.time.ExperimentalTime")
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

application {
    applicationName = "frendb-server"
    mainClass = "com.github.frendb.server.MainKt"
}

dependencies {
    implementation(project(":syncProtocol"))

    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.ktor.server.auth)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.server.call.logging)
    implementation(libs.ktor.server.cors)
    implementation(libs.ktor.server.body.limit)
    implementation(libs.kotlinx.coroutines.core)

    implementation(libs.postgresql)
    implementation(libs.hikari)
    implementation(libs.flyway.core)
    runtimeOnly(libs.flyway.postgresql)
    implementation(libs.logback.classic)

    // Test fixtures: a PostgreSQL for tests and local development (also used by :shared's tests).
    testFixturesApi(project(":syncProtocol"))
    testFixturesApi(libs.embedded.postgres)
    testFixturesApi(platform(libs.embedded.postgres.binaries.bom))
    testFixturesApi(libs.ktor.server.test.host)
    testFixturesImplementation(libs.postgresql)
    testFixturesImplementation(libs.hikari)
    testFixturesImplementation(libs.ktor.server.netty)
    testFixturesImplementation(libs.flyway.postgresql)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.ktor.client.content.negotiation)
}

tasks.test {
    useJUnitPlatform()
    maxHeapSize = "1g"
    environment.putAll(System.getenv().filterKeys { it.startsWith("FRENDB_TEST_DB_") })
}

/**
 * Runs the server against a throwaway embedded PostgreSQL, for local development without
 * Docker: `./gradlew :server:runDev`. It creates an account and prints its token.
 */
tasks.register<JavaExec>("runDev") {
    group = "application"
    description = "Runs the sync server with an embedded PostgreSQL (development only)."
    classpath = sourceSets["testFixtures"].runtimeClasspath
    mainClass = "com.github.frendb.server.testing.DevServerKt"
    standardInput = System.`in`
}
