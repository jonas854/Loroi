import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

val requestedTaskNames = gradle.startParameter.taskNames.map { it.substringAfterLast(':') }
val debugOnlyTaskRequest = requestedTaskNames.isNotEmpty() && requestedTaskNames.all { taskName ->
    taskName.contains("Debug", ignoreCase = true) &&
        !taskName.contains("Release", ignoreCase = true)
}
val keystoreProperties = Properties()
if (!debugOnlyTaskRequest) {
    val keystorePropertiesFile = rootProject.file("keystore.properties")
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { keystoreProperties.load(it) }
    }
}

fun signingValue(envName: String, propertyName: String): String? =
    System.getenv(envName)?.takeIf { it.isNotBlank() }
        ?: keystoreProperties.getProperty(propertyName)?.takeIf { it.isNotBlank() }

val releaseStorePath = if (debugOnlyTaskRequest) null else signingValue("MAOU_KEYSTORE_PATH", "storeFile")
val releaseStorePassword = if (debugOnlyTaskRequest) null else signingValue("MAOU_KEYSTORE_PASSWORD", "storePassword")
val releaseKeyAlias = if (debugOnlyTaskRequest) null else signingValue("MAOU_KEY_ALIAS", "keyAlias")
val releaseKeyPassword = if (debugOnlyTaskRequest) null else signingValue("MAOU_KEY_PASSWORD", "keyPassword")
val releaseKeystoreFile = releaseStorePath?.let { rawPath ->
    val candidate = File(rawPath)
    if (candidate.isAbsolute) candidate else rootProject.file(rawPath)
}?.takeIf { it.isFile }
val hasReleaseSigning = releaseKeystoreFile != null &&
    !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank()

android {
    namespace = "com.jonas.goanime"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.jonas.goanime"
        minSdk = 26
        targetSdk = 35
        versionCode = 41
        versionName = "1.0.32"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            val signingKeystoreFile = releaseKeystoreFile!!
            val signingStorePassword = releaseStorePassword!!
            val signingKeyAlias = releaseKeyAlias!!
            val signingKeyPassword = releaseKeyPassword!!
            create("release") {
                storeFile = signingKeystoreFile
                storePassword = signingStorePassword
                keyAlias = signingKeyAlias
                keyPassword = signingKeyPassword
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("org.jsoup:jsoup:1.18.3")

    // Room / SQLite local database
    val roomVersion = "2.6.1"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")

    // Media3 / ExoPlayer embedded playback (HLS + progressive + headers)
    val media3Version = "1.5.0"
    implementation("androidx.media3:media3-exoplayer:$media3Version")
    implementation("androidx.media3:media3-exoplayer-hls:$media3Version")
    implementation("androidx.media3:media3-ui:$media3Version")
    implementation("androidx.media3:media3-common:$media3Version")
    implementation("androidx.media3:media3-datasource:$media3Version")

    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
}
