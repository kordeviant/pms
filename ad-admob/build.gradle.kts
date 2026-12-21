plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

val enableAdmobSdk = (findProperty("enableAdmobSdk") as String?)?.toBoolean() ?: false

android {
    namespace = "com.tory.pms.ads.admob"
    compileSdk = 34
    buildToolsVersion = "34.0.0"

    defaultConfig {
        minSdk = 24
        buildConfigField("boolean", "SDK_ENABLED", enableAdmobSdk.toString())
        buildConfigField(
            "String",
            "ADMOB_APP_ID",
            "\"${System.getenv("ADMOB_APP_ID") ?: ""}\""
        )
        buildConfigField(
            "String",
            "ADMOB_REWARDED_UNIT_ID",
            "\"${System.getenv("ADMOB_REWARDED_UNIT_ID") ?: ""}\""
        )
        buildConfigField(
            "String",
            "ADMOB_INTERSTITIAL_UNIT_ID",
            "\"${System.getenv("ADMOB_INTERSTITIAL_UNIT_ID") ?: ""}\""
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
    // When enableAdmobSdk=true in private CI (UAE/Oman/Global Play Store releases):
    // implementation("com.google.android.gms:play-services-ads:<verified-version>")
    // implementation("com.google.android.ump:user-messaging-platform:<verified-version>")
}
