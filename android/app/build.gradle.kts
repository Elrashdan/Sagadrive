import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("app.cash.paparazzi")
}

android {
    namespace = "dev.drivebridge.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.drivebridge.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 102
        versionName = "1.35.0-beta"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Optional backup routing: a free OpenRouteService key (email sign-up) as ORS_API_KEY=... in
        // android/local.properties (never commit it). Without it routing uses the keyless FOSSGIS server only.
        val localProps = Properties().apply {
            val f = rootProject.file("local.properties")
            if (f.exists()) f.inputStream().use { load(it) }
        }
        val orsKey = (localProps.getProperty("ORS_API_KEY") ?: System.getenv("ORS_API_KEY") ?: "").trim()
        buildConfigField("String", "ORS_API_KEY", "\"$orsKey\"")

        // -Pemulator: adds the PC emulator CPU to the map library and installs next to the real app, never over it.
        if (project.hasProperty("emulator")) applicationIdSuffix = ".test"
        ndk { abiFilters += if (project.hasProperty("emulator")) listOf("arm64-v8a", "x86_64") else listOf("arm64-v8a") }

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
        aidl = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    // Shizuku: shell rights for the "phone microphone in calls" switch (calls/PhoneMic.kt).
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.activity:activity-compose:1.9.3")
    // Play Services pulls an old Fragment; ActivityResult permission requests need >= 1.3.0.
    implementation("androidx.fragment:fragment-ktx:1.8.5")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation("org.maplibre.gl:android-sdk:11.11.0")
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
}

// Paparazzi 1.3.5 cannot render with Android 36 (its layoutlib lacks the new android.os.Build classes): the unit
// tests (screenshots + loopback) swap the Android 36 test stub jar for one made from Android 35, with AGP's own
// MockableJarGenerator (the same tool AGP uses for its own stub jar). The app itself is built against 36.
tasks.withType<Test>().configureEach {
    val sdk35Jar = android.sdkDirectory.resolve("platforms/android-35/android.jar")
    val mockable35 = layout.buildDirectory.file("mockable-android-35.jar").get().asFile
    doFirst {
        if (!mockable35.exists()) {
            mockable35.parentFile.mkdirs()
            com.android.builder.testing.MockableJarGenerator(false).createMockableJar(sdk35Jar, mockable35)
        }
        classpath = classpath.filter { !(it.name == "android.jar" && it.parentFile?.name == "transformed") } + files(mockable35)
    }
}
