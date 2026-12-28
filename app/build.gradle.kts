import org.gradle.api.tasks.testing.Test

plugins {
 id("com.android.application")
 id("org.jetbrains.kotlin.android")
 id("org.jetbrains.kotlin.plugin.compose")
 id("com.google.devtools.ksp")
 id("androidx.room")
}
android {
 namespace = "com.maino.evolve"
 compileSdk = 35
 defaultConfig {
  applicationId = "com.maino.evolve"
  minSdk = 29
  targetSdk = 35
  versionCode = 1
  versionName = "0.2.0"
  testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
 }
 buildFeatures { compose = true }
 buildTypes {
  getByName("release") {
   isMinifyEnabled = true
   isShrinkResources = true
   proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
  }
 }
 lint {
  abortOnError = true
  warningsAsErrors = false
  checkReleaseBuilds = true
 }
 testOptions { unitTests.isIncludeAndroidResources = true }


 compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
 kotlinOptions { jvmTarget = "17" }
 room { schemaDirectory("$projectDir/schemas") }
}
tasks.withType<Test>().configureEach {
    // Robolectric's runtime artifacts default to repo1.maven.org, which is frequently
    // rate-limited in hosted CI. Use the GCS-hosted Maven Central mirror to avoid shared-host 429 throttling.
    systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2/")
}

dependencies {
 val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
 implementation(composeBom)
 androidTestImplementation(composeBom)
 implementation("androidx.core:core-ktx:1.15.0")
 implementation("androidx.activity:activity-compose:1.9.3")
 implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
 implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
 implementation("androidx.compose.ui:ui")
 implementation("androidx.compose.ui:ui-tooling-preview")
 implementation("androidx.compose.material3:material3")
 implementation("androidx.room:room-runtime:2.7.2")
 implementation("androidx.room:room-ktx:2.7.2")
 implementation("androidx.work:work-runtime-ktx:2.10.0")
 implementation("dev.rikka.shizuku:api:13.1.5")
 implementation("dev.rikka.shizuku:provider:13.1.5")
 ksp("androidx.room:room-compiler:2.7.2")
 testImplementation("junit:junit:4.13.2")
 testImplementation("org.robolectric:robolectric:4.14.1")
 testImplementation("androidx.room:room-testing:2.7.2")
 testImplementation("androidx.work:work-testing:2.10.0")
 testImplementation("androidx.test.ext:junit:1.2.1")
 testImplementation("androidx.test:core:1.6.1")
 testImplementation("org.json:json:20240303")
 androidTestImplementation("androidx.test:runner:1.6.2")
 androidTestImplementation("androidx.test.ext:junit:1.2.1")
 androidTestImplementation("androidx.test:core:1.6.1")
 androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
 androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
 androidTestImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
 androidTestImplementation("androidx.room:room-testing:2.7.2")
 androidTestImplementation("androidx.compose.ui:ui-test-junit4")
 debugImplementation("androidx.compose.ui:ui-tooling")
 debugImplementation("androidx.compose.ui:ui-test-manifest")
}

// Emit JUnit lifecycle events at the normal lifecycle log level so CI logs show
// which test started, passed, failed or was skipped. The watchdog consumes this
// output to distinguish a quiet/stalled Gradle process from active test progress.
tasks.withType<Test>().configureEach {
 testLogging {
  events(
   org.gradle.api.tasks.testing.logging.TestLogEvent.STARTED,
   org.gradle.api.tasks.testing.logging.TestLogEvent.PASSED,
   org.gradle.api.tasks.testing.logging.TestLogEvent.SKIPPED,
   org.gradle.api.tasks.testing.logging.TestLogEvent.FAILED
  )
  exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
  showStandardStreams = false
 }
}
