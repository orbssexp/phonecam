import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val appVersionName: String = Properties().apply {
    rootProject.file("version.properties").inputStream().use { load(it) }
}.getProperty("version")

val versionParts = appVersionName.split(".").map { it.toInt() }
val computedVersionCode = versionParts[0] * 10000 + versionParts[1] * 100 + versionParts[2]

// Release signing comes from env vars or Gradle properties; absent, the build falls back to the debug key.
fun signingValue(env: String, prop: String): String? =
    System.getenv(env) ?: (findProperty(prop) as String?)

val releaseStoreFile = signingValue("ANDROID_KEYSTORE_FILE", "phonecam.keystore.file")

android {
    namespace = "com.orbssexp.phonecam"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.orbssexp.phonecam"
        minSdk = 26
        targetSdk = 37
        versionCode = computedVersionCode
        this.versionName = appVersionName
    }

    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = file(releaseStoreFile)
                storePassword = signingValue("ANDROID_KEYSTORE_PASSWORD", "phonecam.keystore.password")
                keyAlias = signingValue("ANDROID_KEY_ALIAS", "phonecam.key.alias")
                keyPassword = signingValue("ANDROID_KEY_PASSWORD", "phonecam.key.password")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }
}

dependencies {
    implementation(project(":protocol"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.security.crypto)
    implementation(libs.zxing.embedded)
    implementation(libs.zxing.core)
}
