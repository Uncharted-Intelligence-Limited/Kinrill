plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

val kinrillApi = providers.gradleProperty("kinrillApi")
    .orElse(providers.gradleProperty("familyVaultApi"))
    .orElse("http://10.0.2.2:47918")
val kinrillIdentity = providers.gradleProperty("kinrillIdentity")
    .orElse(providers.gradleProperty("familyVaultIdentity"))
    .orElse("https://kinrill.local")

android {
    namespace = "com.uncharted.kinrill"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.uncharted.kinrill"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "API_URL", "\"${kinrillApi.get()}\"")
        buildConfigField("String", "IDENTITY_URL", "\"${kinrillIdentity.get()}\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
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
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.multimult)
    implementation(libs.seeker.connect)
    implementation(libs.seeker.connect.compose)
    implementation(libs.solana.web3)
    implementation(libs.google.code.scanner)
    implementation(libs.zxing.core)
    implementation(libs.androidx.work.runtime)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
