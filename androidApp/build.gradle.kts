import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_11
    }
}
val demoAppId = "ca-app-pub-3940256099942544~3347511713"
val demoInterstitialId = "ca-app-pub-3940256099942544/1033173712"
val releaseAppId = providers.gradleProperty("admobAppId").orElse("").get()
val releaseInterstitialId = providers.gradleProperty("admobInterstitialId").orElse("").get()
require(releaseAppId.isEmpty() && releaseInterstitialId.isEmpty() ||
    releaseAppId.matches(Regex("ca-app-pub-[0-9]{16}~[0-9]{10}")) &&
    releaseInterstitialId.matches(Regex("ca-app-pub-[0-9]{16}/[0-9]{10}")) &&
    !releaseAppId.startsWith("ca-app-pub-3940256099942544") &&
    releaseAppId.substringBefore('~') == releaseInterstitialId.substringBefore('/')) {
    "Provide a matching production AdMob app ID and interstitial ID, or omit both to disable ads."
}

val playBillingPublicKey = providers.gradleProperty("playBillingPublicKey").orElse("").get().trim()
require(playBillingPublicKey.matches(Regex("[A-Za-z0-9+/=]*"))) {
    "Use the base64-encoded Play Billing public key."
}

dependencies {
    implementation(libs.play.billing)
    implementation(libs.compose.material3)
    implementation(libs.google.ads)
    implementation(libs.google.ump)
    testImplementation(libs.junit)
    implementation(project(":shared"))

    implementation(libs.androidx.activity.compose)

    implementation(libs.compose.uiToolingPreview)
    debugImplementation(libs.compose.uiTooling)
}

android {
    namespace = "org.example.project"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "org.retro.pdf"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        buildConfigField("String", "PLAY_BILLING_PUBLIC_KEY", "\"$playBillingPublicKey\"")
        versionCode = 1
        versionName = "1.0"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    buildTypes {
        debug {
            manifestPlaceholders["adMobAppId"] = demoAppId
            buildConfigField("String", "ADMOB_APP_ID", "\"$demoAppId\"")
            buildConfigField("String", "ADMOB_INTERSTITIAL_ID", "\"$demoInterstitialId\"")
        }
        release {
            manifestPlaceholders["adMobAppId"] = releaseAppId
            buildConfigField("String", "ADMOB_APP_ID", "\"$releaseAppId\"")
            buildConfigField("String", "ADMOB_INTERSTITIAL_ID", "\"$releaseInterstitialId\"")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}