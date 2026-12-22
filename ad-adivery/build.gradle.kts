import java.util.Properties

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

val enableAdiverySdk = (findProperty("enableAdiverySdk") as String?)?.toBoolean() ?: false

val localSecrets = Properties().apply {
    val f = rootProject.file("ad-secrets.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun secret(key: String): String =
    (System.getenv(key) ?: localSecrets.getProperty(key) ?: "").trim().replace("\"", "\\\"")

android {
    namespace = "com.tory.pms.ads.adivery"
    compileSdk = 34
    buildToolsVersion = "34.0.0"

    defaultConfig {
        minSdk = 24
        buildConfigField("boolean", "SDK_ENABLED", enableAdiverySdk.toString())
        buildConfigField("String", "ADIVERY_APP_ID", "\"${secret("ADIVERY_APP_ID")}\"")
        buildConfigField("String", "ADIVERY_REWARDED_PLACEMENT_ID", "\"${secret("ADIVERY_REWARDED_PLACEMENT_ID")}\"")
        buildConfigField("String", "ADIVERY_INTERSTITIAL_PLACEMENT_ID", "\"${secret("ADIVERY_INTERSTITIAL_PLACEMENT_ID")}\"")
    }

    sourceSets {
        getByName("main") {
            kotlin.srcDirs(if (enableAdiverySdk) "src/sdkEnabled/kotlin" else "src/sdkDisabled/kotlin")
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
    if (enableAdiverySdk) {
        implementation("com.adivery:sdk:4.10.0")
    }
}
