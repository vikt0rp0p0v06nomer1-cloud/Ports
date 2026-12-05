plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.protobuf")
}
android {
    namespace = "org.ppsspp.ppsspp"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.gow.chains"
        minSdk = 23
        targetSdk = 35
        versionCode = 1
        versionName = "0.2.0"
    }
    buildTypes { release { isMinifyEnabled = false } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        buildConfig = true
        aidl = true
    }
    sourceSets {
        getByName("main") {
            java.srcDir("../third_party/ppsspp/android/src")
            aidl.srcDir("../third_party/ppsspp/android/src")
            res.srcDir("../third_party/ppsspp/android/res")
            res.srcDir("../third_party/ppsspp/android/src/main/res")
            res.srcDir("../third_party/ppsspp/android/normal/res/drawable-xhdpi")
            res.srcDir("../third_party/ppsspp/android/normal/res/values")
            assets.srcDir("../third_party/ppsspp/assets")
            proto.srcDir("../third_party/ppsspp/android/src/main/proto")
        }
    }
}
dependencies {
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.documentfile:documentfile:1.1.0")
    implementation("com.google.protobuf:protobuf-javalite:4.36.2")
}
protobuf {
    protoc { artifact = "com.google.protobuf:protoc:4.36.2" }
    generateProtoTasks {
        all().forEach { task ->
            task.builtins {
                register("java") { option("lite") }
            }
        }
    }
}
