plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val verCode = (project.findProperty("verCode") as String?)?.toIntOrNull() ?: 1

android {
    namespace = "com.elena.caller"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.elena.caller"
        minSdk = 29
        targetSdk = 34
        versionCode = verCode
        versionName = "1.0.$verCode"
    }

    signingConfigs {
        create("elena") {
            storeFile = file("elenacaller.jks")
            storePassword = "elenacaller"
            keyAlias = "elena"
            keyPassword = "elenacaller"
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("elena")
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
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
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-core")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.googlecode.libphonenumber:libphonenumber:8.13.39")
    testImplementation("junit:junit:4.13.2")
}
