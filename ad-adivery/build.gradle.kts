plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

val enableAdiverySdk = (findProperty("enableAdiverySdk") as String?)?.toBoolean() ?: false

android {
    namespace = "com.tory.pms.ads.adivery"
    compileSdk = 34
    buildToolsVersion = "34.0.0"

    defaultConfig {
        minSdk = 24
        buildConfigField("boolean", "SDK_ENABLED", enableAdiverySdk.toString())
        buildConfigField(
            "String",
            "ADIVERY_APP_ID",
            "\"${System.getenv("ADIVERY_APP_ID") ?: ""}\""
        )
        buildConfigField(
            "String",
            "ADIVERY_REWARDED_PLACEMENT_ID",
            "\"${System.getenv("ADIVERY_REWARDED_PLACEMENT_ID") ?: ""}\""
        )
        buildConfigField(
            "String",
            "ADIVERY_INTERSTITIAL_PLACEMENT_ID",
            "\"${System.getenv("ADIVERY_INTERSTITIAL_PLACEMENT_ID") ?: ""}\""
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
    // When enableAdiverySdk=true in private CI:
    // implementation("com.adivery:sdk:<verified-version>")
}
