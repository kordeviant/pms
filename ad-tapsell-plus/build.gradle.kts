plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

val enableTapsellSdk = (findProperty("enableTapsellSdk") as String?)?.toBoolean() ?: false

android {
    namespace = "com.tory.pms.ads.tapsellplus"
    compileSdk = 34
    buildToolsVersion = "34.0.0"

    defaultConfig {
        minSdk = 24
        buildConfigField("boolean", "SDK_ENABLED", enableTapsellSdk.toString())
        buildConfigField(
            "String",
            "TAPSELL_APP_ID",
            "\"${System.getenv("TAPSELL_APP_ID") ?: ""}\""
        )
        buildConfigField(
            "String",
            "TAPSELL_REWARDED_ZONE_ID",
            "\"${System.getenv("TAPSELL_REWARDED_ZONE_ID") ?: ""}\""
        )
        buildConfigField(
            "String",
            "TAPSELL_INTERSTITIAL_ZONE_ID",
            "\"${System.getenv("TAPSELL_INTERSTITIAL_ZONE_ID") ?: ""}\""
        )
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
    // When enableTapsellSdk=true in private CI (after whitelisting com.tory.pms):
    // implementation("ir.tapsell.plus:tapsell-plus-sdk-android:<verified-version>")
    // implementation("com.adivery:sdk:<verified-version>")
}
