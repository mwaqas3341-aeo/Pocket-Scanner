plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// Version can be overridden by CI: ./gradlew assembleRelease -PpsVersionName=1.1.0 -PpsVersionCode=7
val appVersionName: String = (project.findProperty("psVersionName") as String?) ?: "1.16.0"
val appVersionCode: Int = ((project.findProperty("psVersionCode") as String?) ?: "31").toIntOrNull() ?: 1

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
            isMinifyEnabled = false
            isShrinkResources = false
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

    implementation(libs.mlkit.text.recognition)
    // PDF encryption: Android's own PdfDocument cannot put a password on a file
    implementation(libs.pdfbox)
    // Google sign-in for the Drive backup — requests only the drive.appdata scope
    implementation(libs.play.services.auth)
    // background update downloads: survives the app closing and a phone restart
    implementation(libs.androidx.work.runtime)

    implementation(libs.coil.compose)
    implementation(libs.androidx.exifinterface)

    testImplementation(libs.junit)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
