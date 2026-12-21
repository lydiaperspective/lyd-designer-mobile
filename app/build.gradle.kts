plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keyFile = System.getenv("ANDROID_KEYSTORE_PATH")
val storePasswordValue = System.getenv("ANDROID_KEYSTORE_PASSWORD")
val aliasValue = System.getenv("ANDROID_KEY_ALIAS")
val keyPasswordValue = System.getenv("ANDROID_KEY_PASSWORD")?.takeIf { it.isNotBlank() } ?: storePasswordValue
val signingReady = listOf(keyFile, storePasswordValue, aliasValue, keyPasswordValue).all { !it.isNullOrBlank() }

android {
    namespace = "com.lydiaperspective.designer"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.lydiaperspective.designer"
        minSdk = 26
        targetSdk = 35
        versionCode = providers.gradleProperty("releaseVersionCode").orNull?.toInt() ?: 1005
        versionName = providers.gradleProperty("releaseVersionName").orNull ?: "0.1.5"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (signingReady) create("release") {
            storeFile = file(requireNotNull(keyFile))
            storePassword = storePasswordValue
            keyAlias = aliasValue
            keyPassword = keyPasswordValue
        }
    }
    buildTypes {
        debug { applicationIdSuffix = ".debug"; versionNameSuffix = "-debug" }
        release {
            isMinifyEnabled = false
            if (signingReady) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
}
kotlin { jvmToolchain(17) }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.apache.pdfbox:pdfbox:3.0.5")
    testImplementation("org.json:json:20240303")
}
