import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.dagger.hilt.android")
    id("com.google.devtools.ksp")
}

val localConfig = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun configString(name: String): String {
    val value = providers.environmentVariable(name).orNull ?: localConfig.getProperty(name, "")
    return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
ksp { arg("room.schemaLocation", "$projectDir/schemas") }

val appVersion = Properties().apply {
    rootProject.file("version.properties").inputStream().use { load(it) }
}
val baseVersion = appVersion.getProperty("VERSION_NAME")
require(baseVersion.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+"))) { "Invalid VERSION_NAME" }
val appVersionCode = appVersion.getProperty("VERSION_CODE").toInt()
require(appVersionCode in 1..2100000000) { "Invalid VERSION_CODE" }
val previewNumber = appVersion.getProperty("PREVIEW_NUMBER").toInt()
require(previewNumber > 0) { "Invalid PREVIEW_NUMBER" }
val buildCommit = providers.environmentVariable("FLUXA_BUILD_COMMIT").orElse("local").get()
require(buildCommit == "local" || buildCommit.matches(Regex("[a-f0-9]{40}"))) { "Invalid build commit" }
val commitSuffix = buildCommit.take(7)
val signingChannel = providers.environmentVariable("FLUXA_SIGNING_CHANNEL").orNull
val signingPath = providers.environmentVariable("FLUXA_KEYSTORE_PATH").orNull
val signingRequired = providers.gradleProperty("fluxa.requireSigning").orNull == "true"
if (signingPath != null || signingRequired) {
    require(signingChannel in listOf("preview", "stable")) { "Signing channel must be preview or stable" }
    require(!signingPath.isNullOrBlank() && file(signingPath).isFile) { "A persistent signing keystore is required" }
    listOf("FLUXA_KEYSTORE_PASSWORD", "FLUXA_KEY_ALIAS", "FLUXA_KEY_PASSWORD").forEach {
        require(!providers.environmentVariable(it).orNull.isNullOrEmpty()) { "Missing signing configuration: $it" }
    }
}

android {
    namespace = "com.fluxa.app"
    compileSdk = 37
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.fluxa.app"
        minSdk = 26
        targetSdk = 37
        versionCode = appVersionCode
        versionName = baseVersion
        manifestPlaceholders["appLabel"] = "Fluxa"
        buildConfigField("String", "BUILD_COMMIT", "\"$buildCommit\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }

        buildConfigField("String", "INOREADER_CLIENT_ID", configString("INOREADER_CLIENT_ID"))
        buildConfigField("String", "INOREADER_CLIENT_SECRET", configString("INOREADER_CLIENT_SECRET"))
        buildConfigField("String", "INOREADER_REDIRECT_URI", "\"fluxa://oauth/callback\"")
    }

    if (signingPath != null) {
        signingConfigs.create("distribution") {
            storeFile = file(signingPath)
            storePassword = providers.environmentVariable("FLUXA_KEYSTORE_PASSWORD").get()
            keyAlias = providers.environmentVariable("FLUXA_KEY_ALIAS").get()
            keyPassword = providers.environmentVariable("FLUXA_KEY_PASSWORD").get()
        }
    }
    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-dev+$commitSuffix"
            manifestPlaceholders["appLabel"] = "Fluxa Debug"
            buildConfigField("String", "CHANNEL", "\"debug\"")
        }
        release {
            isMinifyEnabled = false
            isDebuggable = false
            buildConfigField("String", "CHANNEL", "\"stable\"")
            if (signingChannel == "stable" && signingPath != null) {
                signingConfig = signingConfigs.getByName("distribution")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        create("preview") {
            initWith(getByName("release"))
            applicationIdSuffix = ".preview"
            versionNameSuffix = "-preview.$previewNumber+$commitSuffix"
            manifestPlaceholders["appLabel"] = "Fluxa Preview"
            matchingFallbacks += "release"
            buildConfigField("String", "CHANNEL", "\"preview\"")
            signingConfig = if (signingChannel == "preview" && signingPath != null)
                signingConfigs.getByName("distribution") else null
        }
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

android.testOptions.unitTests.isIncludeAndroidResources = true
android.testOptions.unitTests.all {
    // Keep Robolectric's downloaded SDK artifacts inside this checkout.
    it.systemProperty("maven.repo.local", rootProject.file(".gradle/robolectric").absolutePath)
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
    implementation("org.jsoup:jsoup:1.24.1")
    val composeBom = platform("androidx.compose:compose-bom:2026.11.01")

    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")
    implementation("androidx.activity:activity-compose:1.13.0")

    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.navigation:navigation-compose:2.10.2")

    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")

    implementation("com.google.dagger:hilt-android:2.60.1")
    ksp("com.google.dagger:hilt-compiler:2.60.1")
    implementation("androidx.hilt:hilt-lifecycle-viewmodel-compose:1.4.0")

    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-moshi:2.11.0")
    implementation("com.squareup.moshi:moshi-kotlin:1.15.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")

    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")

    implementation("androidx.security:security-crypto:1.1.0")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    testImplementation("androidx.work:work-testing:2.12.0")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
