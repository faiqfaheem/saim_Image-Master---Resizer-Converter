plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.parcelize)
}

if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
    apply(plugin = "com.google.firebase.crashlytics")
}

android {
    namespace = "com.image.resizer.pixconverter.pixcompressor.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.image.resizer.pixconverter.pixcompressor.app"
        minSdk = 28
        targetSdk = 37
        versionCode = 2
        versionName = "1.0.2"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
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
        viewBinding = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    compileSdkMinor = 0

    bundle {
        language {
            enableSplit = false
        }
    }
}
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}
base {
    archivesName.set("Image Converter Resizer - ${android.defaultConfig.versionName}-${android.defaultConfig.versionCode}")
}
configurations.configureEach {
    exclude(group = "com.google.android.gms", module = "play-services-ads")
    exclude(group = "com.google.android.gms", module = "play-services-ads-lite")
}
dependencies {
    // AndroidX Core
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.heifwriter)
    implementation(libs.avif.coder)
    implementation(libs.material)

    // Activity & Fragment KTX
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.fragment.ktx)

    // Navigation
    implementation(libs.androidx.navigation.fragment.ktx)
    implementation(libs.androidx.navigation.ui.ktx)

    // Lifecycle
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.livedata.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.common.java8)

    // Coroutines
    implementation(libs.coroutines.android)
    implementation(libs.coroutines.core)

    // UI Components
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.viewpager2)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.cardview)
    implementation(libs.androidx.swiperefreshlayout)

    // Image Loading
    implementation(libs.coil)
    implementation(libs.coil.gif)
    implementation(libs.coil.svg)
    implementation("com.caverock:androidsvg-aar:1.4")

    // Database
    implementation(libs.paperdb)

    // Dimension utilities
    implementation(libs.intuit.sdp)
    implementation(libs.intuit.ssp)

    // Lottie Animations
    implementation(libs.lottie)

    // WorkManager
    implementation(libs.androidx.work.runtime.ktx)

    // ExifInterface & DocumentFile
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.documentfile)

    // Lifecycle Process (App Open Ads foreground observer)
    implementation(libs.androidx.lifecycle.process)

    // Firebase (Analytics, Crashlytics, Messaging, Remote Config)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.analytics)
    implementation(libs.firebase.crashlytics)
    implementation(libs.firebase.messaging)
    implementation(libs.firebase.config)

    // Google Next-Gen Mobile Ads SDK & UMP Consent
    implementation(libs.ads.mobile.sdk)
    implementation(libs.ump)

    // Google Play In-App Updates
    implementation(libs.play.app.update.ktx)
}