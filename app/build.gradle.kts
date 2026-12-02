plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.google.gms.google.services)
}

android {
    namespace = "com.example.petstore"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.petstore"
        minSdk = 24
        targetSdk = 37
        versionCode = 16
        versionName = "1.15"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        val useEmulator = providers.gradleProperty("petstoreEmulator").map { it == "true" }.orElse(false)
        buildConfigField("boolean", "USE_FIREBASE_EMULATORS", useEmulator.get().toString())
        val emulatorHost = providers.gradleProperty("petstoreEmulatorHost").getOrElse("10.0.2.2")
        require(emulatorHost.matches(Regex("[A-Za-z0-9.:-]+")))
        buildConfigField("String", "FIREBASE_EMULATOR_HOST", "\"$emulatorHost\"")
        val authPort = providers.gradleProperty("petstoreAuthPort").getOrElse("9099").toInt()
        val firestorePort = providers.gradleProperty("petstoreFirestorePort").getOrElse("8080").toInt()
        require(authPort in 1..65535 && firestorePort in 1..65535)
        buildConfigField("int", "FIREBASE_AUTH_PORT", authPort.toString())
        buildConfigField("int", "FIREBASE_FIRESTORE_PORT", firestorePort.toString())
    }

    buildFeatures { buildConfig = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
        }
    }

    androidResources {
        noCompress += "onnx"
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(libs.activity.ktx)
    implementation(libs.appcompat)
    implementation(libs.constraintlayout)
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.messaging)

    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.23.2")

    implementation(libs.material)

    testImplementation(libs.junit)
    testImplementation("org.robolectric:robolectric:4.16.1")
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.ext.junit)

    implementation("androidx.navigation:navigation-fragment:2.7.7")
    implementation("androidx.navigation:navigation-ui:2.7.7")

    implementation("androidx.viewpager2:viewpager2:1.0.0")

    implementation("me.relex:circleindicator:2.1.6")

    val roomVersion = "2.6.1"
    implementation("androidx.room:room-runtime:$roomVersion")
    annotationProcessor("androidx.room:room-compiler:$roomVersion")

    implementation("androidx.work:work-runtime:2.9.0")
    implementation("com.squareup.retrofit2:retrofit:2.9.0")
    implementation("com.squareup.retrofit2:converter-gson:2.9.0")

    val glideVersion = "4.16.0"
    implementation("com.github.bumptech.glide:glide:$glideVersion")
    annotationProcessor("com.github.bumptech.glide:compiler:$glideVersion")

    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
}
