import java.util.Properties

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

val enableTapsellSdk = (findProperty("enableTapsellSdk") as String?)?.toBoolean() ?: false

val localSecrets = Properties().apply {
    val f = rootProject.file("ad-secrets.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun secret(key: String): String =
    (System.getenv(key) ?: localSecrets.getProperty(key) ?: "").trim().replace("\"", "\\\"")

android {
    namespace = "com.tory.pms.ads.tapsellplus"
    compileSdk = 34
    buildToolsVersion = "34.0.0"

    defaultConfig {
        minSdk = 24
        buildConfigField("boolean", "SDK_ENABLED", enableTapsellSdk.toString())
        buildConfigField("String", "TAPSELL_APP_ID", "\"${secret("TAPSELL_APP_ID")}\"")
        buildConfigField("String", "TAPSELL_REWARDED_ZONE_ID", "\"${secret("TAPSELL_REWARDED_ZONE_ID")}\"")
        buildConfigField("String", "TAPSELL_INTERSTITIAL_ZONE_ID", "\"${secret("TAPSELL_INTERSTITIAL_ZONE_ID")}\"")
    }

    sourceSets {
        getByName("main") {
            kotlin.srcDirs(if (enableTapsellSdk) "src/sdkEnabled/kotlin" else "src/sdkDisabled/kotlin")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    api(project(":ad-api"))
    implementation(libs.kotlinx.coroutines.android)
    if (enableTapsellSdk) {
        implementation("ir.tapsell.plus:tapsell-plus-sdk-android:2.3.3")
    }
}
