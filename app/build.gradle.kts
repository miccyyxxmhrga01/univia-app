
plugins {
    alias(libs.plugins.android.application)
    id("com.google.gms.google-services")
}

android {
    namespace = "com.example.kayara"

    buildFeatures {
        buildConfig = true
    }

    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.kayara"
        minSdk = 24
        targetSdk = 37
        versionCode = 2
        versionName = "1.1"

        // Publishable client configuration only. The service key stays in the Edge Function.
        buildConfigField("String", "SUPABASE_URL", "\"https://cwruxuwcoxldpyseavbb.supabase.co\"")
        buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"sb_publishable_k4-uk1rV5wALk2RBQmSYkg_XzDoLSol\"")
        // Public web OAuth client already configured in this project's Google provider.
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"210191826357-tpedqc2mpqbivgm7s003dlu6kpmmndef.apps.googleusercontent.com\"")

        testInstrumentationRunner =
            "androidx.test.runner.AndroidJUnitRunner"
    }

    // Release signing for the public download. The key and its passwords live outside the repo, in the
    // user-level ~/.gradle/gradle.properties; without them the release build is simply left unsigned.
    val releaseStore = providers.gradleProperty("UNIVIA_RELEASE_STORE_FILE").orNull
    signingConfigs {
        if (releaseStore != null) create("release") {
            storeFile = file(releaseStore)
            storePassword = providers.gradleProperty("UNIVIA_RELEASE_STORE_PASSWORD").get()
            keyAlias = providers.gradleProperty("UNIVIA_RELEASE_KEY_ALIAS").get()
            keyPassword = providers.gradleProperty("UNIVIA_RELEASE_KEY_PASSWORD").get()
        }
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
            if (releaseStore != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
        isCoreLibraryDesugaringEnabled = true
    }
}

dependencies {

    // ==============================
    // EXISTING ANDROID DEPENDENCIES
    // ==============================

    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation("androidx.credentials:credentials:1.6.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.6.0")
    // 1.2.x requires newer Kotlin metadata than this project's compiler supports.
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    implementation(libs.material)

    testImplementation(libs.junit)
    testImplementation("org.json:json:20250517")
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)

    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("com.github.bumptech.glide:glide:4.16.0")

    // ==============================
    // FIREBASE BOM
    // ==============================


    implementation(platform("com.google.firebase:firebase-bom:34.19.0"))


    // ==============================
    // EXISTING FIREBASE SERVICES
    // ==============================

    // Supabase Authentication
    // Supabase Auth uses the native GoTrue REST API; Tasks keep the existing screen callbacks compatible.
    implementation("com.google.android.gms:play-services-tasks:18.4.0")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")

    // Application data is stored in Supabase Postgres through the bbco-data API.
    // Supabase Auth handles sign-in; Cloudinary stores uploaded files.

    // ==============================
    // NEW: FIREBASE GEMINI AI
    // ==============================

    // Firebase AI Logic
    implementation("com.google.firebase:firebase-ai")

    // Kotlin coroutine lifecycle support
    implementation(
        "androidx.lifecycle:lifecycle-runtime-ktx:2.9.4"
    )

    // ==============================
    // NEW: FIREBASE APP CHECK
    // ==============================

    // For Android Studio debugging
    debugImplementation(
        "com.google.firebase:firebase-appcheck-debug"
    )

    // For release builds
    releaseImplementation(
        "com.google.firebase:firebase-appcheck-playintegrity"
    )

    // ==============================
    // EXISTING CLOUDINARY
    // ==============================

    implementation("com.cloudinary:cloudinary-android:3.1.2")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")

    // ==============================
    // EXISTING VIEWPAGER
    // ==============================

    implementation("androidx.viewpager2:viewpager2:1.1.0")
    implementation("com.google.zxing:core:3.5.4")
}
