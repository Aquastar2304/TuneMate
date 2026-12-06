import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Release signing. The key and its passwords live outside the repository, in
// ~/TuneMate-signing/keystore.properties (or the file named by the TUNEMATE_SIGNING
// environment variable). Gradle reads it at build time only if it exists; without it
// release builds are simply unsigned. Nothing secret is stored in this project.
val signingFile = file(
    System.getenv("TUNEMATE_SIGNING")
        ?: "${System.getProperty("user.home")}/TuneMate-signing/keystore.properties"
)
val signing = Properties().apply {
    if (signingFile.exists()) signingFile.inputStream().use { load(it) }
}
val hasSigning = !signing.getProperty("storeFile").isNullOrBlank()

val apiBase = (findProperty("tunemate.apiBase") as String?)?.trim()?.trimEnd('/')
    ?: "https://tunemate-oeko.onrender.com"
val minifyRelease = (findProperty("tunemate.minify") as String?)?.toBoolean() ?: true

// The shipped build talks HTTPS only (its network security config forbids cleartext too). A
// plain-HTTP API base (the emulator's local backend) is for debug and benchmark builds; refuse to
// package a release with one, so a local test command can never produce a broken store build.
gradle.taskGraph.whenReady {
    val releaseTasks = allTasks.filter { it.project.path == ":app" && Regex("^(assemble|bundle|package)Release$").matches(it.name) }
    if (releaseTasks.isNotEmpty() && !apiBase.startsWith("https://")) {
        throw GradleException("Release builds need an https:// API base (tunemate.apiBase is $apiBase)")
    }
}

android {
    namespace = "com.tunemate.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.tunemate.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 12
        versionName = "8.4"
        buildConfigField("String", "API_BASE", "\"$apiBase\"")
        buildConfigField("String", "WEB_BASE", "\"https://tunemate-web.pages.dev\"")
    }

    signingConfigs {
        create("release") {
            if (hasSigning) {
                // A relative storeFile is relative to keystore.properties, not to this module.
                storeFile = signingFile.parentFile.resolve(signing.getProperty("storeFile"))
                storePassword = signing.getProperty("storePassword")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = minifyRelease
            isShrinkResources = minifyRelease
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasSigning) signingConfig = signingConfigs.getByName("release")
        }
        // Release-like build for measuring (cold start, jank, baseline profile): R8 and resource
        // shrinking on, not debuggable, profileable from the shell (src/benchmark/AndroidManifest.xml).
        // Signed with the debug key and installed beside the debug app (".bench"), so it never
        // replaces or masquerades as the shipped build. Its own network security config
        // (src/benchmark/res/xml) allows plain HTTP to the emulator host 10.0.2.2 only, for the
        // local backend; release keeps the HTTPS-only main config.
        create("benchmark") {
            initWith(getByName("release"))
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            applicationIdSuffix = ".bench"
            versionNameSuffix = "-bench"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/INDEX.LIST")
    }
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        freeCompilerArgs.addAll(
            "-opt-in=androidx.compose.animation.ExperimentalSharedTransitionApi",
            "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi",
        )
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons.extended)
    implementation(libs.compose.google.fonts)
    implementation(libs.compose.tooling.preview)
    debugImplementation(libs.compose.tooling)

    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.core.splashscreen)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.process)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)

    implementation(libs.datastore.preferences)
    implementation(libs.work.runtime)
    implementation(libs.palette)
    implementation(libs.coil.compose)
    implementation(libs.coil.okhttp)
    implementation(libs.okhttp)
    implementation(libs.serialization.json)
    implementation(libs.coroutines.android)
    // Installs src/main/baseline-prof.txt (startup, Home, lists, player) at install / first run, so
    // those paths start AOT-compiled instead of interpreted.
    implementation(libs.profileinstaller)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.org.json)
}

// Copies the newest APK to %USERPROFILE%\Downloads\TuneMate.apk (one file, overwritten).
// Signed release when signing is configured, otherwise the debug APK.
tasks.register<Copy>("copyApkToDownloads") {
    val variant = if (hasSigning) "release" else "debug"
    // Build first, so a stale APK is never copied.
    dependsOn(if (hasSigning) "assembleRelease" else "assembleDebug")
    if (!hasSigning) {
        doFirst {
            logger.warn(
                "Signing is not configured: copying the DEBUG apk. It cannot install over the " +
                    "release-signed version 7 without uninstalling it first."
            )
        }
    }
    from(layout.buildDirectory.dir("outputs/apk/$variant")) {
        include("*.apk")
        rename { "TuneMate.apk" }
    }
    into("${System.getProperty("user.home")}/Downloads")
}
