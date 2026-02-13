plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.example.aifeatures"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.example.aifeatures"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.9.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    // ML Kit Dependencies
    implementation("com.google.mlkit:smart-reply:17.0.3")
    implementation("com.google.mlkit:language-id:17.0.5")
    implementation("com.google.mlkit:translate:17.0.2")
    implementation("com.google.mlkit:entity-extraction:16.0.0-beta5")
    // Correct Summarization dependency
    implementation("com.google.mlkit:genai-summarization:1.0.0-beta1")

    // Guava dependency for ListenableFuture support
    implementation("com.google.guava:guava:32.1.3-android")

    implementation(libs.appcompat)
    implementation(libs.material)
    implementation(libs.activity)
    implementation(libs.constraintlayout)
    testImplementation(libs.junit)
    androidTestImplementation(libs.ext.junit)
    androidTestImplementation(libs.espresso.core)
}
