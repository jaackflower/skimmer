// The Android keyboard. Build: ./gradlew assembleRelease (or sh build.sh without Gradle).
import java.util.Properties

plugins {
    id("com.android.application") version "9.5.3"
}

android {
    namespace = "com.skimmerkeyboard"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.skimmerkeyboard"
        minSdk = 26
        targetSdk = 34
        versionCode = 14
        versionName = "1.13"
    }

    // Release builds are signed with the private key named in ~/.android/skimmer-release.properties
    // (storeFile, storePassword, keyAlias, keyPassword), kept outside the repo. Debug builds use Android's debug key.
    val releaseProps = file(System.getenv("SKIMMER_SIGNING") ?: "${System.getProperty("user.home")}/.android/skimmer-release.properties")
    signingConfigs {
        if (releaseProps.exists()) {
            val p = Properties().apply { releaseProps.inputStream().use { load(it) } }
            create("release") {
                storeFile = file(p.getProperty("storeFile"))
                storePassword = p.getProperty("storePassword")
                keyAlias = p.getProperty("keyAlias")
                keyPassword = p.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    androidResources {
        noCompress += listOf("png", "txt", "tsv")
    }
}

// A computer preview of the keyboard (build/libs/skimmer-preview.jar), so it can be tried and checked on a computer:
// java -jar build/libs/skimmer-preview.jar [--screenshot picture.png]
val previewClasses = tasks.register<JavaCompile>("previewClasses") {
    source(fileTree("preview") { include("**/*.java") })
    source(files("src/main/java/com/skimmerkeyboard/Engine.java", "src/main/java/com/skimmerkeyboard/Themes.java"))
    classpath = files()
    destinationDirectory.set(layout.buildDirectory.dir("preview/classes"))
    options.release.set(8)
    options.encoding = "UTF-8"
    options.compilerArgs.add("-Xlint:-options")
}

val previewJar = tasks.register<Jar>("previewJar") {
    archiveFileName.set("skimmer-preview.jar")
    destinationDirectory.set(layout.buildDirectory.dir("libs"))
    from(previewClasses)
    from("src/main/assets") { include("words_en.txt") }
    manifest { attributes("Main-Class" to "com.skimmerkeyboard.Preview") }
}

tasks.matching { it.name == "assemble" }.configureEach { dependsOn(previewJar) }
