plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "nl.joelnieuwkoop.bladmuziek"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "nl.joelnieuwkoop.bladmuziek"
        // Lager kan niet: MediaPipe, dat het gezicht volgt, vraagt Android 9.
        minSdk = 28
        targetSdk = 36
        versionCode = 7
        versionName = "1.6"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // 32 bits is er voor goedkope tablets en die van Amazon; op alle andere wordt dat deel niet gebruikt.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    // De versie voor dagelijks gebruik: veel vloeiender dan de testversie. Zelfde sleutel, zodat beide over elkaar heen kunnen en de bibliotheek blijft.
    buildTypes { release { signingConfig = signingConfigs.getByName("debug") } }
    buildFeatures { compose = true }
    androidResources { noCompress += "task" }
    testOptions { unitTests.isReturnDefaultValues = true }
    // Schermen tekenen op de Mac zelf, in elk vensterformaat (zie FormatenTest). Beelden komen in ../proef-formaten.
    testOptions { unitTests.isIncludeAndroidResources = true }
    testOptions { unitTests.all { it.maxHeapSize = "2g"; it.maxParallelForks = 4; it.systemProperty("beelden", rootDir.resolve("../proef-formaten").path); it.systemProperty("robolectric.createActivityContexts", "true") } }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.core:core-ktx:1.20.0")
    val camerax = "1.7.0"
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    // Opnames afspelen: tempo en toonhoogte los van elkaar.
    implementation("androidx.media3:media3-exoplayer:1.11.2")
    implementation("com.google.mediapipe:tasks-vision:1.5.0")
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    // Alleen voor FormatenTest: Android op de JVM, zonder emulator.
    testImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.test.espresso:espresso-core:3.7.0")
}
