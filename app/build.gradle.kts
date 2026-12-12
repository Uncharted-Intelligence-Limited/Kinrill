import com.android.build.api.variant.BuildConfigField
import java.net.URI

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

val kinrillApi = providers.gradleProperty("kinrillApi")
    .orElse(providers.gradleProperty("familyVaultApi"))
val kinrillIdentity = providers.gradleProperty("kinrillIdentity")
    .orElse(providers.gradleProperty("familyVaultIdentity"))
val signDebugWithReviewKey = providers.gradleProperty("kinrillSignDebug").map(String::toBooleanStrict).getOrElse(false)

fun endpoint(value: String, property: String, httpsOnly: Boolean): URI {
    val uri = runCatching { URI(value.trim()) }.getOrNull()
    val schemes = if (httpsOnly) setOf("https") else setOf("http", "https")
    require(uri != null && uri.scheme in schemes && uri.host != null && uri.rawUserInfo == null &&
        uri.rawQuery == null && uri.rawFragment == null) {
        "$property must be an absolute ${if (httpsOnly) "HTTPS" else "HTTP or HTTPS"} URL without credentials, a query or a fragment."
    }
    return uri
}

fun endpointString(uri: URI) = uri.toASCIIString().trimEnd('/')
fun configString(uri: URI) = "\"${endpointString(uri)}\""

val defaultIdentity = kinrillIdentity.orElse("https://kinrill.local")
    .map { endpoint(it, "kinrillIdentity", true) }
val defaultApi = kinrillApi.orElse("http://10.0.2.2:47918")
    .map { endpoint(it, "kinrillApi", false) }

val reviewSigningVariables = listOf(
    "KINRILL_REVIEW_KEYSTORE",
    "KINRILL_REVIEW_STORE_PASSWORD",
    "KINRILL_REVIEW_KEY_ALIAS",
    "KINRILL_REVIEW_KEY_PASSWORD",
)
val reviewSigning = reviewSigningVariables.associateWith { providers.environmentVariable(it).orNull }
val reviewKeystore = reviewSigning.getValue("KINRILL_REVIEW_KEYSTORE")?.let(::file)
if (reviewSigning.values.any { it != null }) {
    require(reviewSigning.values.all { !it.isNullOrBlank() }) {
        "Set all four Kinrill review signing variables: ${reviewSigningVariables.joinToString()}."
    }
    require(reviewKeystore?.isFile == true) { "KINRILL_REVIEW_KEYSTORE must point to a keystore file." }
}

abstract class BundleDevnet : Exec() {
    @get:OutputDirectory abstract val assetsDir: DirectoryProperty
}

// Keep npm ci away from a developer's running API and its node_modules.
val sdkDir = layout.buildDirectory.dir("kinrill/sdk")
val installDevnet = tasks.register<Exec>("installDevnet") {
    val manifests = listOf("package.json", "package-lock.json", ".npmrc").map { rootDir.resolve("server/$it") }
    val destination = sdkDir.get().asFile
    inputs.files(manifests)
    outputs.dir(destination.resolve("node_modules"))
    workingDir(destination)
    doFirst {
        destination.mkdirs()
        manifests.forEach { it.copyTo(destination.resolve(it.name), overwrite = true) }
    }
    val npm = if (System.getProperty("os.name").startsWith("Windows")) "npm.cmd" else "npm"
    commandLine(npm, "ci", "--ignore-scripts", "--no-audit", "--no-fund", "--include=dev")
    if (gradle.startParameter.isOffline) args("--offline")
}

val stageDevnet = tasks.register<Sync>("stageDevnet") {
    from(rootDir.resolve("server")) {
        include("mobile/*.mjs", "chain/*.ts", "chain/*.mjs", "*.mjs")
    }
    into(sdkDir.map { it.dir("src") })
}

val bundleDevnet = tasks.register<BundleDevnet>("bundleDevnet") {
    dependsOn(installDevnet)
    inputs.files(stageDevnet)
    inputs.files(rootDir.resolve("server/package-lock.json"), rootDir.resolve("server/package.json"))
    workingDir(sdkDir)
    assetsDir.set(layout.buildDirectory.dir("generated/kinrill/assets"))
    commandLine("node", "src/mobile/build.mjs", assetsDir.file("devnet.js").get().asFile.absolutePath)
}

android {
    namespace = "com.uncharted.kinrill"
    compileSdk = 37
    if (providers.gradleProperty("kinrillTestReview").orNull == "true") testBuildType = "review"

    defaultConfig {
        applicationId = "com.uncharted.kinrill"
        minSdk = 26
        targetSdk = 37
        versionCode = 2
        versionName = "0.1.1"
        buildConfigField("String", "API_URL", configString(defaultApi.get()))
        buildConfigField("String", "IDENTITY_URL", configString(defaultIdentity.get()))
        manifestPlaceholders["kinrillLinkHost"] = defaultIdentity.get().host.lowercase()
        manifestPlaceholders["kinrillApiUrl"] = endpointString(defaultApi.get())
        manifestPlaceholders["kinrillIdentityUrl"] = endpointString(defaultIdentity.get())

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    val reviewSigningConfig = reviewKeystore?.let { keystore ->
        signingConfigs.create("review") {
            storeFile = keystore
            storePassword = reviewSigning.getValue("KINRILL_REVIEW_STORE_PASSWORD")
            keyAlias = reviewSigning.getValue("KINRILL_REVIEW_KEY_ALIAS")
            keyPassword = reviewSigning.getValue("KINRILL_REVIEW_KEY_PASSWORD")
        }
    } ?: signingConfigs.getByName("debug")

    buildTypes {
        debug {
            if (signDebugWithReviewKey) {
                require(reviewKeystore != null) { "Set the Kinrill review signing variables to use -PkinrillSignDebug=true." }
                signingConfig = reviewSigningConfig
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        create("review") {
            initWith(getByName("release"))
            proguardFiles("review-proguard-rules.pro")
            testProguardFiles("test-proguard-rules.pro")
            matchingFallbacks += "release"
            signingConfig = reviewSigningConfig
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

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(bundleDevnet, BundleDevnet::assetsDir)
    }
    onVariants(selector().withBuildType("review")) { variant ->
        val api = kinrillApi.orElse("").map { endpoint(it, "kinrillApi", true) }
        val identity = kinrillIdentity.map { endpoint(it, "kinrillIdentity", true) }
            .orElse(api.map { URI(it.scheme, it.authority, null, null, null) })
        val fields = checkNotNull(variant.buildConfigFields)
        fields.put("API_URL", api.map { BuildConfigField("String", configString(it), null) })
        fields.put("IDENTITY_URL", identity.map { BuildConfigField("String", configString(it), null) })
        variant.manifestPlaceholders.put("kinrillLinkHost", identity.map { it.host.lowercase() })
        variant.manifestPlaceholders.put("kinrillApiUrl", api.map { endpointString(it) })
        variant.manifestPlaceholders.put("kinrillIdentityUrl", identity.map { endpointString(it) })
    }
}

dependencies {
    constraints {
        implementation(libs.androidx.fragment) {
            because("The Google code scanner brings an older Fragment release that predates the Activity Result API.")
        }
    }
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
