import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties
plugins {
    alias(libs.plugins.androidApplication)
    id("org.jetbrains.kotlin.android")
    id("org.lsposed.lsplugin.jgit") version "1.1" 
    id("org.lsposed.lsplugin.resopt") version "1.6" 
    id("org.lsposed.lsplugin.apksign") version "1.4"
    id("org.lsposed.lsplugin.apktransform") version "1.2" 
}

val releaseName: String by rootProject
// Four-digit code: MAJOR (1 digit) * 1000 + MINOR (2 digits) * 10 + PATCH (1 digit).
val releaseParts = releaseName.split('.')
require(releaseParts.size == 3) { "releaseName must be MAJOR.MINOR.PATCH: $releaseName" }
val releaseNumbers = releaseParts.map { part ->
    part.toIntOrNull() ?: error("releaseName segment is not a number: $part")
}
val releaseMajor = releaseNumbers[0]
val releaseMinor = releaseNumbers[1]
val releasePatch = releaseNumbers[2]
require(releaseMajor in 0..9) { "releaseName major must be 0..9: $releaseName" }
require(releaseMinor in 0..99) { "releaseName minor must be 0..99: $releaseName" }
require(releasePatch in 0..9) { "releaseName patch must be 0..9: $releaseName" }
val releaseCode = releaseMajor * 1000 + releaseMinor * 10 + releasePatch
require(releaseCode > 0) { "releaseName produces a non-positive versionCode: $releaseName" }
val releaseCodeText = releaseCode.toString().padStart(4, '0')
val releaseVersionName = "mikufans-v$releaseName-$releaseCodeText"
val signingPropertiesFile = rootProject.file("keystore.properties")
val signingProperties = Properties().apply {
    if (signingPropertiesFile.isFile) {
        signingPropertiesFile.inputStream().use { load(it) }
    }
}

fun signingValue(name: String): String? {
    val envName = when (name) {
        "releaseStoreFile" -> "RELEASE_STORE_FILE"
        "releaseStorePassword" -> "RELEASE_STORE_PASSWORD"
        "releaseKeyAlias" -> "RELEASE_KEY_ALIAS"
        "releaseKeyPassword" -> "RELEASE_KEY_PASSWORD"
        else -> null
    }
    return envName?.let { System.getenv(it) }
        ?.takeIf { it.isNotBlank() }
        ?: providers.gradleProperty(name).orNull?.takeIf { it.isNotBlank() }
        ?: signingProperties.getProperty(name)?.takeIf { it.isNotBlank() }
}

listOf(
    "releaseStoreFile",
    "releaseStorePassword",
    "releaseKeyAlias",
    "releaseKeyPassword",
).forEach { name ->
    signingValue(name)?.let { extensions.extraProperties.set(name, it) }
}

apksign {
    storeFileProperty = "releaseStoreFile"
    storePasswordProperty = "releaseStorePassword"
    keyAliasProperty = "releaseKeyAlias"
    keyPasswordProperty = "releaseKeyPassword"
}

apktransform {
    copy {
        when (it.buildType) {
            "release" -> file("${it.name}/$releaseVersionName.apk")
            else -> null
        }
    }
}

android {
    namespace = "im.majo.mikufans"
    compileSdk = 37
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "im.majo.mikufans"
        minSdk = 27
        targetSdk = 37
        versionCode = releaseCode
        versionName = releaseVersionName
        buildConfigField("String", "RELEASE_NAME", "\"$releaseName\"")

        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    buildFeatures {
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
            freeCompilerArgs.addAll(
            "-Xno-param-assertions",
            "-Xno-call-assertions",
            "-Xno-receiver-assertions",
            "-language-version=2.0",
            )
        }
    }
}

configurations.all {
    exclude("org.jetbrains.kotlin", "kotlin-stdlib-jdk7")
    exclude("org.jetbrains.kotlin", "kotlin-stdlib-jdk8")
}

dependencies {
    compileOnly(libs.libxposed.api)
    implementation(libs.libxposed.service)
    implementation(libs.okhttp)
    testImplementation(libs.junit)
}
