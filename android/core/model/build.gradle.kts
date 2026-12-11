import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Pure Kotlin. No Android, no rendering library. Everything in here is the
// platform-neutral document model that the iOS and web apps must match, so it
// stays fast to test on a plain JVM.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    // The linked-folder format is JSON. Only the tree API is used: no compiler plugin, no reflection.
    api(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.truth)
}

// The shared vectors in docs/spec/fixtures are read by the tests: a change to them reruns the tests.
tasks.withType<Test>().configureEach {
    inputs.dir(rootProject.layout.projectDirectory.dir("../docs/spec/fixtures"))
        .withPropertyName("sharedFixtures")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}
