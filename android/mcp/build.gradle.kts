import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The Bansho connector for Claude: a Model Context Protocol server, run on a
// computer, that reads and adds to the notebooks in a linked folder. It shares
// the document model and the folder format with the app, so both always agree.
plugins {
    alias(libs.plugins.kotlin.jvm)
    application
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

application {
    mainClass.set("app.bansho.mcp.MainKt")
    applicationName = "bansho-mcp"
    // Draws pages off screen: no window, no icon in the Dock.
    applicationDefaultJvmArgs = listOf("-Djava.awt.headless=true")
}

dependencies {
    implementation(project(":core:model"))
    // Draws imported PDF pages under the ink when a page is shown to Claude.
    implementation(libs.pdfbox)

    testImplementation(libs.junit)
    testImplementation(libs.truth)
}

tasks.test {
    systemProperty("java.awt.headless", "true")
}
