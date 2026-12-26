import groovy.json.JsonSlurper
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Sharing groups online needs a Firebase project. Without this file the app builds and works, offline.
val firebase: Map<String, String> = file("google-services.json").takeIf { it.exists() }?.let { settings ->
    fun Any?.at(key: String) = (this as Map<*, *>)[key]
    val root = JsonSlurper().parse(settings)
    val client = (root.at("client") as List<*>).first()
    mapOf(
        "PROJECT" to root.at("project_info").at("project_id").toString(),
        "APP" to client.at("client_info").at("mobilesdk_app_id").toString(),
        "KEY" to (client.at("api_key") as List<*>).first().at("current_key").toString(),
        // Type 3 is the server's own client, which Google sign-in issues tokens for.
        "WEB_CLIENT" to (client.at("oauth_client") as List<*>)
            .firstOrNull { it.at("client_type") == 3 }?.at("client_id")?.toString().orEmpty(),
    )
}.orEmpty()

android {
    namespace = "com.splitwiseclone"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.splitwiseclone"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "1.2.0"
        listOf("PROJECT", "APP", "KEY", "WEB_CLIENT").forEach { name ->
            buildConfigField("String", "FIREBASE_$name", "\"${firebase[name].orEmpty()}\"")
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        // For handing to friends: as fast and small as a release, but it installs over the debug builds
        // already on people's phones.
        create("beta") {
            initWith(getByName("release"))
            applicationIdSuffix = ".debug"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            ndk {
                abiFilters.clear()
                abiFilters += listOf("arm64-v8a", "armeabi-v7a")
            }
        }
        debug {
            applicationIdSuffix = ".debug"
            isDebuggable = true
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

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            useLegacyPackaging = false
        }
    }

    sourceSets {
        getByName("main") {
            jniLibs.srcDirs("src/main/jniLibs")
        }
    }

    testOptions {
        unitTests {
            isReturnDefaultValues = true
            isIncludeAndroidResources = true
            all { test ->
                // ScreenRenderTest runs the real engine; build it first with `cargo build -p splitwise-ffi`.
                val cargoTarget = System.getenv("CARGO_TARGET_DIR") ?: rootProject.file("target").path
                test.systemProperty("java.library.path", "$cargoTarget/debug")
                // A rebuilt engine means the tests have to run again.
                test.inputs.files(fileTree("$cargoTarget/debug") { include("*splitwise_core.dll", "*splitwise_core.so", "*splitwise_core.dylib") })
                test.systemProperty("screens.dir", layout.buildDirectory.dir("screens").get().asFile.path)
                test.maxHeapSize = "2g"
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.biometric)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.coil.compose)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services)
    implementation(libs.googleid)
    implementation(libs.kotlinx.coroutines.play.services)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
}
