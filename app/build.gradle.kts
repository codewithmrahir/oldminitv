plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.mtv.minitv"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.mtv.minitv"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("debugConfig") {
            storeFile = file("${rootDir}/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debugConfig")
        }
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
    implementation("androidx.core:core-ktx:1.19.0")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("com.google.android.material:material:1.14.0")
    implementation("androidx.activity:activity-ktx:1.14.0-alpha01")
    implementation("androidx.constraintlayout:constraintlayout:2.2.2")
    implementation("androidx.cardview:cardview:1.0.0")
    implementation("androidx.recyclerview:recyclerview:1.4.0")

    // Media3 ExoPlayer
    implementation("androidx.media3:media3-exoplayer:1.11.0")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.0")
    implementation("androidx.media3:media3-exoplayer-dash:1.11.0")
    implementation("androidx.media3:media3-ui:1.11.0")
    implementation("androidx.media3:media3-exoplayer-smoothstreaming:1.11.0")

    // Image Loader (Channel Logo ke liye)
    implementation("com.github.bumptech.glide:glide:5.0.9")
    // Official LibVLC engine (Dolby AC-3, E-AC-3, MP2 audio decoders ke liye)
    implementation("org.videolan.android:libvlc-all:3.6.0-eap13")
        // LibVLC dependency
        implementation("org.videolan.android:libvlc-all:3.6.0")
    implementation("com.android.volley:volley:1.2.1")
    }
