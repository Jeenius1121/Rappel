plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Numéro de version : fourni par la CI (minutes écoulées depuis le 01/01/2026),
// donc toujours croissant d'une publication à l'autre. C'est ce numéro que
// l'application compare pour savoir si une mise à jour est disponible.
val rappelVersionCode = providers.environmentVariable("RAPPEL_VERSION_CODE").orNull?.toIntOrNull() ?: 1
val rappelVersionName = providers.environmentVariable("RAPPEL_VERSION_NAME").orNull ?: "dev"
// Dépôt GitHub où sont publiées les mises à jour (Releases).
val updateRepo = providers.environmentVariable("RAPPEL_UPDATE_REPO").orNull ?: "Jeenius1121/Rappel"

android {
    namespace = "com.rappel.app"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.rappel.app"
        minSdk = 26
        targetSdk = 36
        versionCode = rappelVersionCode
        versionName = rappelVersionName
        buildConfigField("String", "UPDATE_REPO", "\"$updateRepo\"")

        ndk {
            // Le moteur du mot-clé (Vosk) est natif : on garde les deux architectures ARM
            // (99 % des téléphones) pour limiter la taille du téléchargement.
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        create("release") {
            // Même clé pour toutes les versions : indispensable pour que les mises à jour
            // s'installent par-dessus l'application existante.
            storeFile = rootProject.file("keystore/rappel-release.jks")
            storePassword = "rappel-update-key"
            keyAlias = "rappel"
            keyPassword = "rappel-update-key"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        // Bibliothèques natives compressées dans l'APK : téléchargement plus léger.
        jniLibs.useLegacyPackaging = true
        resources.excludes += listOf("META-INF/*.kotlin_module", "META-INF/AL2.0", "META-INF/LGPL2.1")
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        // Tests « fumée » Robolectric : l'appli tourne dans un Android simulé.
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.11.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-process:2.11.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.work:work-runtime-ktx:2.12.0")

    // Détection hors-ligne du mot-clé (mode mains libres).
    implementation("com.alphacephei:vosk-android:0.3.75")
    implementation("net.java.dev.jna:jna:5.18.1@aar")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
