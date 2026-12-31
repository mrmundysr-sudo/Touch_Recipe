plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.mundymorning.touchrecipe"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.mundymorning.touchrecipe"
        minSdk = 26
        targetSdk = 36
        versionCode = (System.getenv("TR_VERSION_CODE") ?: "1").toInt()
        versionName = "1.6.0"
        manifestPlaceholders["appLabel"] = "@string/app_name"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ksp { arg("room.schemaLocation", "$projectDir/schemas") }
    }

    // Release signing material is never stored in the repository. CI / the owner supply it through
    // environment variables; without them the release variant is built unsigned.
    val keystorePath = System.getenv("TR_KEYSTORE")
    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("TR_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("TR_KEY_ALIAS")
                keyPassword = System.getenv("TR_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystorePath != null) signingConfig = signingConfigs.getByName("release")
        }
        debug {
            // -PsideBySide makes a test copy that installs next to an existing one, leaving its recipes alone.
            if (providers.gradleProperty("sideBySide").isPresent) manifestPlaceholders["appLabel"] = "Recipe Beta"
            applicationIdSuffix = if (providers.gradleProperty("sideBySide").isPresent) ".beta" else ".debug"
            versionNameSuffix = "-debug"
        }
        // What the store would get, for trying out: just as fast and just as small, but under a name of its own, so it installs next to
        // the app that is already on a phone and leaves its recipes alone. Signed with this machine's test key.
        create("preview") {
            initWith(getByName("release"))
            applicationIdSuffix = ".preview"
            manifestPlaceholders["appLabel"] = "Recipe Preview"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    // -PstudioAbi=arm64-v8a builds for one processor type (a much smaller APK); -PstudioAbi=arm64-v8a,armeabi-v7a for new and old phones alike.
    providers.gradleProperty("studioAbi").orNull?.let { abis -> defaultConfig.ndk.abiFilters += abis.split(',').map(String::trim).filter(String::isNotEmpty) }
    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES",
            // Tables for post-quantum ciphers that come with the PDF reader's crypto library. The app never uses them; they add about 9 MB.
            "org/bouncycastle/pqc/**")
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
            all {
                // Optional: run Robolectric from a pre-downloaded directory (restricted networks).
                System.getenv("ROBOLECTRIC_DEPS_DIR")?.let { dir ->
                    it.systemProperty("robolectric.offline", "true")
                    it.systemProperty("robolectric.dependency.dir", dir)
                }
                it.maxHeapSize = "3g"
                it.jvmArgs("-XX:+UseParallelGC")
            }
        }
    }
    sourceSets["androidTest"].assets.srcDir("$projectDir/schemas")
    // The engines' own tests run on a real phone too: Android matches text with ICU, not with Java's regular expressions, and the two differ in places
    // no computer shows. (Tests that need Robolectric stay here, see the filter below.)
    listOf("core", "shop").forEach { sourceSets["androidTest"].kotlin.srcDir("src/test/java/com/mundymorning/touchrecipe/$it") }
    sourceSets["androidTest"].resources.srcDirs("src/test/resources", "../tests/fixtures")
    sourceSets["test"].resources.srcDir("../tests/fixtures")
    lint { abortOnError = false; checkReleaseBuilds = false }
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().matching { "AndroidTest" in it.name }.configureEach {
    exclude { f -> !f.isDirectory && "src/test/java" in f.file.invariantSeparatorsPath && f.file.readText().let { "org.robolectric" in it || "AndroidJUnit4" in it } }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.jsoup)
    implementation(libs.mlkit.text.recognition)
    // Shopping list: barcode scanning with the live camera.
    implementation(libs.mlkit.barcode)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    // Reads the text a PDF already contains (Apache-2.0). Used before any OCR.
    implementation(libs.pdfbox.android)

    // Only for the tests: Compose 1.8's update loop can drop a change that another thread reports while it is collecting changes (repaired in 1.9). On a phone
    // everything is reported from the main thread; the test library does it from the thread a database call ended on, and one test in about two hundred waited for ever.
    testImplementation("androidx.compose.runtime:runtime:1.9.5")
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.androidx.room.testing)
    debugImplementation(libs.compose.ui.test.manifest)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.core)
}
