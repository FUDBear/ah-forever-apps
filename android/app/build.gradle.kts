import javax.inject.Inject

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}
// Firebase's app config (google-services.json) is not in the repo. Without it the app still builds and runs,
// with the AI features answered only by the phone's own model.
if (file("google-services.json").exists()) { apply(plugin = "com.google.gms.google-services") }

android {
    namespace = "com.tms.ahforever"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.tms.ahforever"
        minSdk = 26
        targetSdk = 37
        versionCode = 2
        versionName = "1.0"
    }
    // The upload key for Google Play is not in the repo. release.sh asks for its password and passes these in;
    // without them a release build is simply left unsigned.
    val uploadKeystore = System.getenv("AHF_KEYSTORE")
    if (uploadKeystore != null) {
        signingConfigs {
            create("upload") {
                storeFile = file(uploadKeystore)
                storePassword = System.getenv("AHF_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("AHF_KEY_ALIAS") ?: "upload"
                keyPassword = System.getenv("AHF_KEY_PASSWORD") ?: System.getenv("AHF_KEYSTORE_PASSWORD")
            }
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (uploadKeystore != null) signingConfig = signingConfigs.getByName("upload")
        }
    }
    testOptions { unitTests.isReturnDefaultValues = true }
    // The unit tests read the same saved copies of the live JSON as the iPhone app's tests, where they live.
    sourceSets { getByName("test") { resources.srcDir("../../ios/AHForeverTests/Fixtures") } }
}

// The art kit is shared with the iPhone app. It is copied into the app from where it lives on every build,
// so there is no second copy in the repo to fall behind. Farms and their pictures are not packed in: the app
// downloads them (see FirestoreFarmSource and FarmArt).
abstract class SharedAssets @Inject constructor(private val files: FileSystemOperations) : DefaultTask() {
    @get:InputDirectory abstract val art: DirectoryProperty
    @get:OutputDirectory abstract val out: DirectoryProperty
    @TaskAction fun copy() { files.sync { from(art) { into("art") }; into(out) } }
}
val sharedAssets = tasks.register<SharedAssets>("sharedAssets") {
    art.set(layout.projectDirectory.dir("../../design/assets"))
}
androidComponents.onVariants { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(sharedAssets, SharedAssets::out)
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("io.coil-kt.coil3:coil-compose:3.6.3")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.6.3")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    // The no-ads membership is a Google Play subscription.
    implementation("com.android.billingclient:billing-ktx:9.1.0")
    // Firebase AI Logic: Gemini in the cloud, and Gemini Nano on phones that have it. The on-device half is
    // not in the Firebase BoM yet, so the versions are pinned here.
    implementation("com.google.firebase:firebase-ai:18.2.0")
    implementation("com.google.firebase:firebase-ai-ondevice:16.0.0-beta08")
    implementation("com.google.firebase:firebase-appcheck-playintegrity:20.1.0")
    implementation("com.google.firebase:firebase-appcheck-debug:20.1.0")
    // Remote Config holds the cloud model names, so a model can be swapped without a new version of the app.
    implementation("com.google.firebase:firebase-config:24.0.1")
    // The farm list is a document in Firestore, so farms can change without a new version of the app.
    implementation("com.google.firebase:firebase-firestore:27.2.0")
    // Gemini Nano straight from the phone, for when the app is built without a Firebase project.
    implementation("com.google.mlkit:genai-prompt:1.0.0-beta5")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
}
