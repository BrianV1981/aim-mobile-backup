plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.aim.mobilebackup"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.aim.mobilebackup"
        minSdk = 24
        targetSdk = 36
        versionCode = 29
        versionName = "0.8.0"
    }

    // Reproducible F-Droid / FOSS compliance: exclude Google Play encrypted dependency metadata block.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    val requireReleaseSigning = System.getenv("AIM_REQUIRE_RELEASE_SIGNING") == "true"
    val releaseKeystorePath = System.getenv("AIM_KEYSTORE_PATH")
    if (!releaseKeystorePath.isNullOrBlank() && file(releaseKeystorePath).exists()) {
        signingConfigs {
            create("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = System.getenv("AIM_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("AIM_KEY_ALIAS")
                keyPassword = System.getenv("AIM_KEY_PASSWORD")
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    } else if (requireReleaseSigning) {
        throw GradleException("AIM_REQUIRE_RELEASE_SIGNING=true, but AIM_KEYSTORE_PATH is missing or unreadable.")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfigs.findByName("release")?.let { signingConfig = it }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
      compose = true
      aidl = false
      buildConfig = false
      shaders = false
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
            all {
                it.maxHeapSize = "2048m"
                it.systemProperty("robolectric.logging.enabled", "false")
            }
        }
    }

    packaging {
      resources {
        excludes += "/META-INF/{AL2.0,LGPL2.1}"
        excludes += "META-INF/DEPENDENCIES"
        excludes += "META-INF/LICENSE"
        excludes += "META-INF/LICENSE.txt"
        excludes += "META-INF/license.txt"
        excludes += "META-INF/NOTICE"
        excludes += "META-INF/NOTICE.txt"
        excludes += "META-INF/notice.txt"
        excludes += "META-INF/ASL2.0"
      }
    }
}

kotlin {
    jvmToolchain(17)
}

base {
    archivesName.set("aim-mobile-backup-v${android.defaultConfig.versionName}")
}

dependencies {
    implementation("androidx.biometric:biometric:1.1.0")
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  // Core Android dependencies
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.fragment.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)

  // Arch Components
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  // Compose
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons)
  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)
  // Instrumented tests
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  // Local tests: jUnit, coroutines, MockWebServer, headless Robolectric + WorkManager + Compose UI
  testImplementation(composeBom)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.okhttp.mockwebserver)
  testImplementation(libs.okhttp.tls)
  testImplementation(libs.robolectric)
  testImplementation(libs.androidx.test.core)
  testImplementation(libs.androidx.test.ext.junit)
  testImplementation(libs.androidx.work.testing)
  testImplementation(libs.androidx.compose.ui.test.junit4)

  // Instrumented tests: jUnit rules and runners
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)

  // Navigation & Background Scheduling
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.work.runtime.ktx)

  // Serialization & HTTP Transport
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.okhttp)
}
