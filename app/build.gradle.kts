plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

val pmsAdProvider = (findProperty("pmsAdProvider") as String?)?.lowercase() ?: "noop"
val validProviders = setOf("noop", "tapsell-plus", "adivery", "ir-waterfall", "admob")
require(pmsAdProvider in validProviders) {
    "Unsupported pmsAdProvider='$pmsAdProvider'. Expected one of: $validProviders"
}

val gitCommit: String = runCatching {
    val proc = ProcessBuilder("git", "rev-parse", "--short=8", "HEAD")
        .directory(rootDir)
        .redirectErrorStream(true)
        .start()
    proc.inputStream.bufferedReader().readText().trim().ifEmpty { "unknown" }
}.getOrDefault("unknown")

android {
    namespace = "com.tory.pms"
    compileSdk = 34
    buildToolsVersion = "34.0.0"

    defaultConfig {
        applicationId = "com.tory.pms"
        minSdk = 24
        targetSdk = 34
        versionCode = 2
        versionName = "0.2.0"

        buildConfigField("String", "AD_PROVIDER_ID", "\"$pmsAdProvider\"")
        buildConfigField("String", "GIT_COMMIT", "\"$gitCommit\"")
        buildConfigField("String", "UPDATE_MANIFEST_URL", "\"https://tory.ir/releases/pms/apps.json\"")
        buildConfigField("String", "SOURCE_REPO_URL", "\"https://github.com/tory-org/discounts-tory-helpers\"")
    }

    flavorDimensions += "channel"
    productFlavors {
        create("irDirect") {
            dimension = "channel"
            // Same applicationId per project decision: com.tory.pms
            buildConfigField("boolean", "ALLOW_SMS_INBOX_SCAN", "true")
            buildConfigField("boolean", "ALLOW_SELF_UPDATE", "true")
            buildConfigField("String", "DEFAULT_MERCHANTS_ASSET", "\"merchants_ir.json\"")
            buildConfigField("String", "AD_CONFIG_URL", "\"https://tory.ir/releases/pms/ad-config-ir.json\"")
        }
        create("globalStore") {
            dimension = "channel"
            // Store-safe: zero READ_SMS, zero RECEIVE_SMS, zero REQUEST_INSTALL_PACKAGES
            buildConfigField("boolean", "ALLOW_SMS_INBOX_SCAN", "false")
            buildConfigField("boolean", "ALLOW_SELF_UPDATE", "false")
            buildConfigField("String", "DEFAULT_MERCHANTS_ASSET", "\"merchants_global.json\"")
            buildConfigField("String", "AD_CONFIG_URL", "\"\"")
        }
    }

    signingConfigs {
        val ksPath = System.getenv("PMS_KEYSTORE_PATH")
        if (!ksPath.isNullOrBlank() && file(ksPath).exists()) {
            create("release") {
                storeFile = file(ksPath)
                storePassword = System.getenv("PMS_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("PMS_KEY_ALIAS")
                keyPassword = System.getenv("PMS_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    buildFeatures {
        viewBinding = true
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
    implementation(project(":core-parser"))
    implementation(project(":core-ai"))
    implementation(project(":core-storage"))
    implementation(project(":core-bg"))
    implementation(project(":ad-api"))

    when (pmsAdProvider) {
        "tapsell-plus" -> implementation(project(":ad-tapsell-plus"))
        "adivery" -> implementation(project(":ad-adivery"))
        "ir-waterfall" -> implementation(project(":ad-ir-waterfall"))
        "admob" -> implementation(project(":ad-admob"))
        else -> implementation(project(":ad-noop"))
    }

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.google.material)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}
