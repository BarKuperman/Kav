import java.security.MessageDigest
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The key Kav signs its requests to its own server with. It never goes in the repository: local.properties here,
// a secret for the release build on GitHub.
val liveKey: String = System.getenv("KAV_LIVE_KEY")?.takeIf { it.isNotBlank() }
    ?: Properties().apply { rootProject.file("local.properties").takeIf { it.exists() }?.reader()?.use { load(it) } }
        .getProperty("kav.liveKey").orEmpty()

// -PkavFdroid: the build F-Droid makes. Kav's own updater is left out (BuildConfig.UPDATER, src/fdroid's manifest), as
// F-Droid updates it, and the APK carries no dependency block, which F-Droid's scanner refuses. Off unless asked for.
val fdroid = project.hasProperty("kavFdroid")

// -PkavDevId's id, as the block below reads it, for Kav payments' package beside this Kav's (null without it).
val devId: String? = project.findProperty("kavDevId")?.toString()?.trim()?.let { if (it.isEmpty() || it == "true") "dev" else it }
// Kav payments (pay/), the second app paying needs: its package pairs with this Kav's (uk.noammm.kav.pay, or
// uk.noammm.kav.pay.<id> beside uk.noammm.kav.<id>), the same key signs both, and its version is gradle.properties'.
val payPackage = "uk.noammm.kav.pay" + (devId?.let { ".$it" } ?: "")

android {
    namespace = "uk.noammm.kav"
    compileSdk = 36

    defaultConfig {
        applicationId = "uk.noammm.kav"
        minSdk = 26
        targetSdk = 35
        versionCode = 54
        versionName = "5.3"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // MapLibre's renderer is native code. Every phone Kav can reach is arm64;
        // x86_64 stays so the release APK still installs on the emulator.
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        buildConfigField("String", "KAV_LIVE_KEY", "\"$liveKey\"")
        buildConfigField("boolean", "UPDATER", (!fdroid).toString())
        buildConfigField("String", "PAY_PACKAGE", "\"$payPackage\"")
        // Where setup offers turning Play Protect's scanning off for Kav payments (PlayProtect): after an install it
        // blocked, or with -PkavProtectFirst=true before the first try too.
        buildConfigField("boolean", "PROTECT_FIRST", (project.findProperty("kavProtectFirst") == "true").toString())
        manifestPlaceholders["payPackage"] = payPackage
    }

    // The part of paying both apps compile: the tickets as Kav keeps them and Rav-Pass's ticket screens (paycommon/).
    sourceSets.getByName("main").java.srcDir("../paycommon/src/main/java")

    if (fdroid) {
        for (type in listOf("debug", "release")) sourceSets.getByName(type).manifest.srcFile("src/fdroid/AndroidManifest.xml")
        dependenciesInfo { includeInApk = false; includeInBundle = false }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Signed with the local debug key: there is no store listing, and an update
            // only installs over the previous one if both carry the same signature.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    // -PkavDevId: a test build with its own id and name, so it installs beside the real Kav on a phone.
    // -PkavDevId alone gives uk.noammm.kav.dev, "Kav dev"; -PkavDevId=perf gives uk.noammm.kav.perf, "Kav perf", so
    // two test builds can sit side by side. The release build then also turns profileable, to be measured as shipped.
    // Off unless asked for; nothing else changes.
    if (project.hasProperty("kavDevId")) {
        val id = project.property("kavDevId").toString().trim().let { if (it.isEmpty() || it == "true") "dev" else it }
        require(Regex("[a-z][a-z0-9]{0,15}").matches(id)) { "kavDevId: one short lower-case word" }
        val res = project.layout.buildDirectory.dir("generated/kavDevId/res").get().asFile
        File(res, "values/strings.xml").apply {
            parentFile.mkdirs()
            writeText("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n    <string name=\"app_name\">Kav $id</string>\n</resources>\n")
        }
        for (type in listOf("debug", "release")) {
            buildTypes.getByName(type).applicationIdSuffix = ".$id"
            sourceSets.getByName(type).res.srcDirs(res)
        }
        buildTypes.getByName("release").isProfileable = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }

    androidResources { ignoreAssetsPattern = "*.kav:*.kav.gz" }

    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}

// Kav payments as Kav installs it: the APK in assets/kavpay/kavpay.apk, its SHA-256 and version in kavpay.json beside
// it. Each Kav build packs the same build type of Kav payments, signed by the same key. F-Droid's build, which never
// installs it, takes no APK and writes only the version: a hash of a signed file would differ with every signing key,
// and the same source has to give the same Kav wherever it's built.
abstract class PackKavPay : DefaultTask() {
    @get:Optional @get:InputFile abstract val apk: RegularFileProperty
    @get:Input abstract val versionCode: Property<Int>
    @get:OutputDirectory abstract val out: DirectoryProperty

    @TaskAction fun run() {
        val dir = out.get().asFile.resolve("kavpay")
        dir.deleteRecursively(); dir.mkdirs()
        val sha = apk.orNull?.asFile?.let { file ->
            file.copyTo(dir.resolve("kavpay.apk"))
            MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
        }
        dir.resolve("kavpay.json").writeText("{" + (sha?.let { "\"sha256\":\"$it\"," } ?: "") + "\"versionCode\":${versionCode.get()}}")
    }
}

androidComponents {
    onVariants { v ->
        val type = v.buildType ?: return@onVariants
        val cap = type.replaceFirstChar { it.uppercase() }
        val pack = tasks.register<PackKavPay>("packKavPay${v.name.replaceFirstChar { it.uppercase() }}") {
            // F-Droid installs Kav payments from F-Droid (KavPay.openStore): nothing of its APK inside Kav.
            if (!fdroid) {
                dependsOn(":pay:assemble$cap")
                apk.set(project(":pay").layout.buildDirectory.file("outputs/apk/$type/pay-$type.apk"))
            }
            versionCode.set(project.property("kav.payVersionCode").toString().toInt())
        }
        v.sources.assets?.addGeneratedSourceDirectory(pack, PackKavPay::out)
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.maplibre.gl:android-sdk-vulkan-opengl:13.7.1")
    // The same OkHttp MapLibre ships with, for its client (GovMapTiles).
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Puts the app's and Compose's baseline profiles in place for Android to compile ahead of time. Compose brings 1.3.1,
    // which gives up on Android 15 and newer ("unsupported ART version"), so those phones never got either profile.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    // A script in Google's Street View frame, so one finger turns it (StreetView.kt).
    implementation("androidx.webkit:webkit:1.18.0")
    // Reading a bus QR code with the camera, and drawing a ticket's QR for the inspector.
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    implementation("com.google.zxing:core:3.5.4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
