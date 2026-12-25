import groovy.json.JsonOutput
import java.security.MessageDigest
import java.util.HexFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application") version "8.13.2"
    id("org.jetbrains.kotlin.android") version "2.2.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.21"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.2.21"
    id("com.google.gms.google-services") version "4.4.4" apply false
}

if (file("google-services.json").isFile) {
    apply(plugin = "com.google.gms.google-services")
}

val releaseCode = providers.environmentVariable("COOP_ANDROID_VERSION_CODE").orNull?.toInt() ?: 1
val releaseName = providers.environmentVariable("COOP_ANDROID_VERSION_NAME").orNull ?: "0.1.0"
require(releaseCode > 0) { "COOP_ANDROID_VERSION_CODE must be positive" }
require(releaseName.isNotBlank() && releaseName.length <= 64) {
    "COOP_ANDROID_VERSION_NAME must contain at most 64 characters"
}

val signingKeys = listOf(
    "COOP_ANDROID_KEYSTORE_FILE",
    "COOP_ANDROID_KEYSTORE_PASSWORD",
    "COOP_ANDROID_KEY_ALIAS",
    "COOP_ANDROID_KEY_PASSWORD",
).associateWith { providers.environmentVariable(it).orNull?.takeIf(String::isNotBlank) }
val releaseSigningConfigured = signingKeys.values.all { it != null }
require(releaseSigningConfigured || signingKeys.values.all { it == null }) {
    "Set all four COOP_ANDROID signing variables together"
}

android {
    namespace = "fish.nerdswhofish.coop.child"
    compileSdk = 36

    defaultConfig {
        applicationId = "fish.nerdswhofish.coop.child"
        minSdk = 28
        targetSdk = 36
        versionCode = releaseCode
        versionName = releaseName
    }

    if (releaseSigningConfigured) {
        signingConfigs.create("production") {
            storeFile = file(signingKeys.getValue("COOP_ANDROID_KEYSTORE_FILE")!!)
            storePassword = signingKeys.getValue("COOP_ANDROID_KEYSTORE_PASSWORD")
            keyAlias = signingKeys.getValue("COOP_ANDROID_KEY_ALIAS")
            keyPassword = signingKeys.getValue("COOP_ANDROID_KEY_PASSWORD")
        }
    }
    buildTypes.named("release") {
        if (releaseSigningConfigured) signingConfig = signingConfigs.getByName("production")
        isMinifyEnabled = true
        isShrinkResources = true
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
}

dependencies {
    val compose = platform("androidx.compose:compose-bom:2025.06.01")
    implementation(compose)
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.2")
    implementation("androidx.lifecycle:lifecycle-process:2.9.2")
    implementation("androidx.work:work-runtime-ktx:2.10.5")
    implementation(platform("com.google.firebase:firebase-bom:35.3.0"))
    implementation("com.google.firebase:firebase-messaging")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.3.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}

val stageDirectory = layout.buildDirectory.dir("outputs/coop-release")
val signedApk = layout.buildDirectory.file("outputs/apk/release/app-release.apk")

tasks.register("stageRelease") {
    group = "distribution"
    description = "Stage a signed APK and its matching Android update manifest"
    dependsOn("assembleRelease")
    inputs.file(signedApk)
    inputs.property("versionCode", releaseCode)
    inputs.property("versionName", releaseName)
    outputs.dir(stageDirectory)
    doLast {
        require(releaseSigningConfigured) { "Configure release signing before staging a release" }
        val output = stageDirectory.get().asFile
        val apk = signedApk.get().asFile.copyTo(output.resolve("cooper-watch-$releaseCode.apk"), overwrite = true)
        val digest = MessageDigest.getInstance("SHA-256")
        apk.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count == -1) break
                digest.update(buffer, 0, count)
            }
        }
        val manifest = mapOf(
            "versionCode" to releaseCode,
            "versionName" to releaseName,
            "apkUrl" to apk.name,
            "sha256" to HexFormat.of().formatHex(digest.digest()),
            "size" to apk.length(),
        )
        output.resolve("latest.json").writeText(JsonOutput.prettyPrint(JsonOutput.toJson(manifest)) + "\n")
    }
}
