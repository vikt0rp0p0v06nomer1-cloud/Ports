import java.net.URL
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// Fetch the four licensed game-reference images during CI packaging.
// They are bundled into the APK; the installed launcher works offline.

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.protobuf")
}

val prepareGodOfWarArtwork by tasks.registering {
    val assetsDir = layout.projectDirectory.dir("src/main/assets")
    outputs.file(assetsDir.file("gow_art.zip"))
    doLast {
        val outDir = assetsDir.asFile
        outDir.mkdirs()
        val images = linkedMapOf(
            "gow_ghost_cover.webp" to "https://image.api.playstation.com/cdn/UP9000/CUSA01623_00/loRksslb1sxNXDDYbyr3rWVwDngHctUj.png",
            "gow_chains_cover.webp" to "https://pbs.twimg.com/media/GVsJTNxWMAAcRY0.jpg",
            "gow_menu_background.webp" to "https://cdn.mobygames.com/screenshots/15981543-god-of-war-chains-of-olympus-psp-shot-from-the-intro-movie.png",
        )
        val temp = File(layout.buildDirectory.dir("gow-artwork-download").get().asFile, "").apply { mkdirs() }
        val downloaded = linkedMapOf<String, java.io.File>()
        images.forEach { (name, address) ->
            val target = File(temp, name)
            if (!target.isFile || target.length() < 2048L) {
                URL(address).openConnection().apply {
                    connectTimeout = 20000
                    readTimeout = 30000
                    setRequestProperty("User-Agent", "Mozilla/5.0 AndroidLauncherBuild/1.0")
                }.getInputStream().use { source ->
                    target.outputStream().use { destination -> source.copyTo(destination) }
                }
            }
            check(target.length() >= 2048L) { "Artwork download failed or empty: $name" }
            check(javax.imageio.ImageIO.read(target) != null) {
                "Artwork is not a decodable image (server may have returned an HTML error page): $name"
            }
            downloaded[name] = target
        }
        val archive = assetsDir.file("gow_art.zip").asFile
        ZipOutputStream(archive.outputStream().buffered()).use { zip ->
            downloaded.forEach { (name, file) ->
                zip.putNextEntry(ZipEntry(name))
                file.inputStream().use { source -> source.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }
}
tasks.matching { it.name == "preBuild" }.configureEach {
    dependsOn(prepareGodOfWarArtwork)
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
    flavorDimensions += "game"
    productFlavors {
        create("gow") {
            dimension = "game"
            manifestPlaceholders["appLabel"] = "God of War: Chains of Olympus"
            buildConfigField("boolean", "IS_COD", "false")
            buildConfigField("boolean", "IS_GHOST", "false")
            buildConfigField("boolean", "IS_DUO", "false")
            buildConfigField("boolean", "IS_AC", "false")
            buildConfigField("boolean", "IS_SOCOM", "false")
        }
        create("cod") {
            dimension = "game"
            applicationId = "com.cod.roadstovictory"
            manifestPlaceholders["appLabel"] = "Call of Duty: Roads to Victory"
            buildConfigField("boolean", "IS_COD", "true")
            buildConfigField("boolean", "IS_GHOST", "false")
            buildConfigField("boolean", "IS_DUO", "false")
            buildConfigField("boolean", "IS_AC", "false")
            buildConfigField("boolean", "IS_SOCOM", "false")
        }

        create("gowDuo") {
            dimension = "game"
            applicationId = "com.gow.mobilecollection"
            manifestPlaceholders["appLabel"] = "God of War Collection"
            buildConfigField("boolean", "IS_COD", "false")
            buildConfigField("boolean", "IS_GHOST", "false")
            buildConfigField("boolean", "IS_DUO", "true")
            buildConfigField("boolean", "IS_AC", "false")
            buildConfigField("boolean", "IS_SOCOM", "false")
        }
        create("gowGhost") {
            dimension = "game"
            applicationId = "com.gow.ghostofsparta"
            manifestPlaceholders["appLabel"] = "God of War: Ghost of Sparta"
            buildConfigField("boolean", "IS_COD", "false")
            buildConfigField("boolean", "IS_GHOST", "true")
            buildConfigField("boolean", "IS_DUO", "false")
            buildConfigField("boolean", "IS_AC", "false")
            buildConfigField("boolean", "IS_SOCOM", "false")
        }
        create("acBloodlines") {
            dimension = "game"
            applicationId = "com.assassinscreed.bloodlines.mobile"
            manifestPlaceholders["appLabel"] = "Assassin’s Creed: Bloodlines"
            buildConfigField("boolean", "IS_COD", "false")
            buildConfigField("boolean", "IS_GHOST", "false")
            buildConfigField("boolean", "IS_DUO", "false")
            buildConfigField("boolean", "IS_AC", "true")
            buildConfigField("boolean", "IS_SOCOM", "false")
        }
        create("socomTrilogy") {
            dimension = "game"
            applicationId = "com.socom.fireteambravo.trilogy"
            manifestPlaceholders["appLabel"] = "SOCOM PSP Trilogy"
            buildConfigField("boolean", "IS_COD", "false")
            buildConfigField("boolean", "IS_GHOST", "false")
            buildConfigField("boolean", "IS_DUO", "false")
            buildConfigField("boolean", "IS_AC", "false")
            buildConfigField("boolean", "IS_SOCOM", "true")
        }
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
            assets.srcDir("../third_party/ppsspp/assets")
        }
    }
}
dependencies {
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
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
