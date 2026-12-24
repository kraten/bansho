import java.util.Properties
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.roborazzi)
}

// Release signing is read from a file that is never committed. Without it the
// release build is still produced, just unsigned, so forks and CI can build.
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use(::load)
}
val hasReleaseKeystore = keystoreProperties.getProperty("storeFile") != null

android {
    namespace = "app.bansho"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        applicationId = "app.bansho"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 3
        versionName = "0.2.1"
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Reproducible, store-neutral builds: no Google-encrypted dependency blob
    // inside the APK or bundle.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
        checkDependencies = true
        warningsAsErrors = false
        // Security-relevant checks are promoted so they can never slip through.
        error += setOf(
            "ExportedContentProvider",
            "ExportedReceiver",
            "ExportedService",
            "HardcodedDebugMode",
            "SetWorldReadable",
            "SetWorldWritable",
            "UnsafeIntentLaunch",
            "UnspecifiedImmutableFlag",
        )
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

/**
 * Copies the licence texts from the top of the repository into the app's
 * assets, under `legal/`. Every APK then carries the notices the licences of
 * the work it includes ask for, from the one copy that is kept up to date.
 */
abstract class CopyNotices : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val notices: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun copy() {
        val folder = output.get().asFile.resolve("legal")
        folder.deleteRecursively()
        folder.mkdirs()
        notices.files.forEach { it.copyTo(folder.resolve(it.name), overwrite = true) }
    }
}

// ML Kit makes its parts by name, with their empty constructor. R8 cannot see
// that and may drop it, and then only a release crashes, where no test runs.
// So a release without those constructors is not built.
tasks.matching { it.name == "minifyReleaseWithR8" }.configureEach {
    val kept = layout.buildDirectory.file("outputs/mapping/release/seeds.txt")
    doLast {
        val lines = kept.get().asFile.readLines().toSet()
        val parts = lines.filter { it.startsWith("com.google.mlkit.") && it.endsWith("Registrar") }
        val broken = parts.filter { "$it: ${it.substringAfterLast('.')}()" !in lines }
        if (parts.isEmpty() || broken.isNotEmpty()) {
            throw GradleException("R8 dropped what ML Kit starts with (see proguard-rules.pro): ${broken.ifEmpty { listOf("every part") }}")
        }
    }
}

val copyNotices = tasks.register<CopyNotices>("copyNotices") {
    notices.from(rootProject.file("../THIRD_PARTY_NOTICES.md"), rootProject.file("../LICENSE"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copyNotices, CopyNotices::output)
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:data"))

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.work.runtime)
    implementation(libs.play.services.auth)
    // Reads handwriting into a box of words, only once the person turns writing to type on.
    implementation(libs.mlkit.digital.ink)
    // Takes the background out of a picture, only once the person agrees; its model comes through Play services.
    implementation(libs.mlkit.subject.segmentation)
    constraints {
        implementation(libs.okhttp) {
            because("ML Kit's handwriting reader asks for 3.12.1, which can accept the wrong certificate (CVE-2021-0341)")
        }
    }

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    implementation(libs.androidx.ink.authoring)
    implementation(libs.androidx.ink.brush)
    implementation(libs.androidx.ink.geometry)
    implementation(libs.androidx.ink.rendering)
    implementation(libs.androidx.ink.strokes)
    implementation(libs.androidx.motionprediction)

    testImplementation(platform(libs.androidx.compose.bom))
    // A test that plays another device writes to a database of its own.
    testImplementation(libs.androidx.room.runtime)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    testImplementation(libs.truth)
}
