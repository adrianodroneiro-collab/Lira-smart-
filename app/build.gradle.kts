plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.lirasmart.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.lirasmart.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "2.0.0"
    }

    signingConfigs {
        create("release") {
            val signingValues = listOf(
                providers.environmentVariable("SIGNING_STORE_FILE").orNull,
                providers.environmentVariable("SIGNING_STORE_PASSWORD").orNull,
                providers.environmentVariable("SIGNING_KEY_ALIAS").orNull,
                providers.environmentVariable("SIGNING_KEY_PASSWORD").orNull
            )
            if (signingValues.all { !it.isNullOrBlank() }) {
                storeFile = file(signingValues[0]!!)
                storePassword = signingValues[1]
                keyAlias = signingValues[2]
                keyPassword = signingValues[3]
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val signingInputs = listOf(
                "SIGNING_STORE_FILE",
                "SIGNING_STORE_PASSWORD",
                "SIGNING_KEY_ALIAS",
                "SIGNING_KEY_PASSWORD"
            )
            if (signingInputs.all {
                    !providers.environmentVariable(it).orNull.isNullOrBlank()
                }
            ) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = JavaVersion.VERSION_17.toString()
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui:1.8.2")
    implementation("androidx.compose.ui:ui-tooling-preview:1.8.2")
    implementation("androidx.compose.foundation:foundation:1.8.2")
    implementation("androidx.compose.material3:material3:1.3.2")
    implementation("androidx.media:media:1.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    debugImplementation("androidx.compose.ui:ui-tooling:1.8.2")
    testImplementation("junit:junit:4.13.2")
}
