plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val providerAuthority = "com.madeleine.stamp.stickercontentprovider"

android {
    namespace = "com.madeleine.stamp"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.madeleine.stamp"
        minSdk = 30
        targetSdk = 35
        versionCode = 4
        versionName = "1.3"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        manifestPlaceholders["contentProviderAuthority"] = providerAuthority
        buildConfigField("String", "CONTENT_PROVIDER_AUTHORITY", "\"$providerAuthority\"")
    }

    buildTypes {
        release {
            // Versión optimizada para instalar en el celular: R8 reduce el código y quita recursos sin usar
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            testProguardFiles("proguard-test-rules.pro")
            if (project.findProperty("stamp.testBuildType") == "release") proguardFile("proguard-release-tests.pro")
            // Misma llave que la versión de depuración (%USERPROFILE%\.android\debug.keystore):
            // así se instala encima sin borrar los paquetes. Es una app personal, no va a Play Store.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    // Para correr las pruebas contra la versión optimizada: -Pstamp.testBuildType=release
    testBuildType = (project.findProperty("stamp.testBuildType") as String?) ?: "debug"
    buildFeatures {
        compose = true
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
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("com.google.android.material:material:1.12.0") // solo para el tema XML (Material 3 DayNight)
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Vista previa de GIF y WebP animados
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-gif:2.7.0")

    // Decodificar GIF cuadro por cuadro (reemplaza a android.graphics.Movie, que está obsoleto)
    implementation("com.github.bumptech.glide:gifdecoder:4.16.0")

    // Quitar fondo con IA (corre en el propio celular)
    implementation("com.google.android.gms:play-services-mlkit-subject-segmentation:16.0.0-beta1")

    // Pruebas
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core:1.6.1")
}
