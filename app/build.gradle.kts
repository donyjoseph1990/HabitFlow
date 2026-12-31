plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val verCode = (System.getenv("HF_VERSION_CODE")?.toIntOrNull() ?: 101).coerceAtLeast(1)
val verName = System.getenv("HF_VERSION_NAME")?.takeIf { it.isNotBlank() } ?: "1.0.1"

val ksPath = System.getenv("KEYSTORE_PATH") ?: ""
val ksPass = System.getenv("KEYSTORE_PASSWORD") ?: ""
val ksAlias = System.getenv("KEY_ALIAS") ?: ""
val ksKeyPass = System.getenv("KEY_PASSWORD") ?: ""
val hasKeystore = ksPath.isNotBlank() && file(ksPath).exists() &&
    ksPass.isNotBlank() && ksAlias.isNotBlank() && ksKeyPass.isNotBlank()

android {
    namespace = "com.dony.habitflow"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.dony.habitflow"
        minSdk = 26
        targetSdk = 36
        versionCode = verCode
        versionName = verName

        buildConfigField(
            "String",
            "UPDATE_URL",
            "\"https://github.com/donyjoseph1990/HabitFlow/releases/latest/download/update.json\""
        )
    }

    signingConfigs {
        if (hasKeystore) {
            create("release") {
                storeFile = file(ksPath)
                storePassword = ksPass
                keyAlias = ksAlias
                keyPassword = ksKeyPass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (hasKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.04.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
}
