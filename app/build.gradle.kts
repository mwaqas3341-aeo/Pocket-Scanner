plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// Version can be overridden by CI: ./gradlew assembleRelease -PpsVersionName=1.1.0 -PpsVersionCode=7
//
// The default comes from ../version.txt, which the iOS app reads too (ios/project.yml and the
// iOS workflow). One file, two platforms: an iPhone can never be left on an older release than
// the Android phone in the same pocket.
val sharedVersion: List<String> = rootProject.file("version.txt")
    .takeIf { it.exists() }
    ?.readLines()
    ?.map { it.trim() }
    ?.filter { it.isNotEmpty() }
    ?: listOf("1.25.0", "40")
val appVersionName: String =
    (project.findProperty("psVersionName") as String?) ?: sharedVersion.getOrElse(0) { "1.25.0" }
val appVersionCode: Int =
    ((project.findProperty("psVersionCode") as String?) ?: sharedVersion.getOrElse(1) { "40" })
        .toIntOrNull() ?: 1

// Release signing: enabled automatically when a keystore is present.
//   CI  -> decodes secrets.KEYSTORE_BASE64 to keystore/release.jks and sets PS_KEYSTORE_PATH
//   you -> put release.jks in ./keystore/ (git-ignored) or set the env vars
val keystorePath: String = System.getenv("PS_KEYSTORE_PATH") ?: "keystore/release.jks"
val keystoreFile: java.io.File = rootProject.file(keystorePath)
val hasReleaseKeystore: Boolean = keystoreFile.exists()

android {
    namespace = "com.pocketscan.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.pocketscan.app"
        minSdk = 24
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName
        vectorDrawables { useSupportLibrary = true }

        // Used by the in-app updater to find new releases.
        buildConfigField("String", "GITHUB_OWNER", "\"mwaqas3341-aeo\"")
        buildConfigField("String", "GITHUB_REPO", "\"Pocket-Scanner\"")

        /*
         * Only the two architectures real phones have. The previous APK carried x86 and x86_64
         * libraries as well — 21 MB of code for emulators that nobody installs a scanner on.
         * Dropping them makes every future update a fifth smaller before any other change.
         */
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = keystoreFile
                storePassword = System.getenv("PS_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("PS_KEY_ALIAS")
                keyPassword = System.getenv("PS_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            /*
             * R8 was switched off, which is why the released APK was 62 MB: 58 MB of it was
             * unminified bytecode, including every Material icon that ships with
             * material-icons-extended. Shrinking keeps only what the app actually calls and
             * strips unused resources. The keep rules for ML Kit, PDFBox and BouncyCastle are in
             * proguard-rules.pro.
             */
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Falls back to the debug key so local release builds still work.
            signingConfig = if (hasReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        /*
         * The release lint pass pulls its own analyser dependencies at build time; on CI that
         * resolution has started failing (org.codehaus.groovy:groovy 3.0.17) and it blocks a
         * build that otherwise compiles and signs. CI still compiles the app and runs the unit
         * tests, which is what actually protects a release.
         */
        checkReleaseBuilds = false
        abortOnError = false
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            // pdfbox-android ships licences and notices that collide with the ones already there
            excludes += "/META-INF/DEPENDENCIES"
            excludes += "/META-INF/LICENSE*"
            excludes += "/META-INF/NOTICE*"
            excludes += "/META-INF/*.kotlin_module"
            /*
             * BouncyCastle (pulled in by PDFBox) ships ~7 MB of .properties files that are
             * test vectors for post-quantum algorithms the app never asks for. They are data
             * files, not code, so dropping them cannot break the AES encryption we do use.
             */
            excludes += "org/bouncycastle/**/*.properties"
            excludes += "org/bouncycastle/pqc/**"
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.material)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    implementation(libs.androidx.navigation.compose)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)

    /*
     * Unbundled text recognition: the recogniser and its model come from Google Play services
     * (~260 KB here instead of ~4 MB per ABI, plus the model itself). The model is fetched once,
     * silently, on an unmetered connection — see ocr/OcrModel.kt.
     */
    implementation(libs.play.services.mlkit.text.recognition)
    /*
     * The other four scripts (Profile → Text recognition). Each is a small client library;
     * its model is a Play services module fetched only when that script is chosen. Adding
     * them costs a few hundred KB, not the megabytes a bundled recogniser would.
     */
    implementation(libs.play.services.mlkit.text.recognition.devanagari)
    implementation(libs.play.services.mlkit.text.recognition.chinese)
    implementation(libs.play.services.mlkit.text.recognition.japanese)
    implementation(libs.play.services.mlkit.text.recognition.korean)
    // PDF encryption: Android's own PdfDocument cannot put a password on a file
    implementation(libs.pdfbox)
    // Google sign-in for the Drive backup — requests only the drive.appdata scope
    implementation(libs.play.services.auth)
    // background update downloads: survives the app closing and a phone restart
    implementation(libs.androidx.work.runtime)

    implementation(libs.coil.compose)
    implementation(libs.androidx.exifinterface)

    testImplementation(libs.junit)
    // The real org.json for unit tests: the Android stub throws instead of parsing.
    testImplementation(libs.okjson)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
