// Kav payments: the second app paying with Rav-Pass needs. It holds what Google Play Protect blocks a sideloaded app
// for, Kav's ticket reader (an accessibility service), and draws the button back to Kav over Rav-Pass as that service's
// own window, so Kav itself declares neither. Kav installs it when the rider turns paying on (KavPay), and the two talk
// only through Kav's PayBridge, which takes nobody but an app signed by Kav's own key.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The same -PkavDevId as Kav's build: Kav payments then pairs with that test Kav (uk.noammm.kav.pay.<id> beside
// uk.noammm.kav.<id>), keeping its name.
val devId: String? = project.findProperty("kavDevId")?.toString()?.trim()?.let { if (it.isEmpty() || it == "true") "dev" else it }
val kavPackage = "uk.noammm.kav" + (devId?.let { ".$it" } ?: "")

android {
    namespace = "uk.noammm.kav.pay"
    compileSdk = 36

    defaultConfig {
        applicationId = "uk.noammm.kav.pay" + (devId?.let { ".$it" } ?: "")
        // The ticket reader needs Android 11 (screenshots of a window, TicketView.supported); Kav never offers it below.
        minSdk = 30
        targetSdk = 35
        versionCode = project.property("kav.payVersionCode").toString().toInt()
        versionName = project.property("kav.payVersionName").toString()
        buildConfigField("String", "KAV_PACKAGE", "\"$kavPackage\"")
        buildConfigField("boolean", "TICKET_TIMING", (project.findProperty("kavTicketTiming") == "true").toString())
        manifestPlaceholders["kavPackage"] = kavPackage
    }

    sourceSets.getByName("main").java.srcDir("../paycommon/src/main/java")

    // -PkavFdroid, as in Kav's build: no dependency block in the APK, which F-Droid's scanner refuses.
    if (project.hasProperty("kavFdroid")) dependenciesInfo { includeInApk = false; includeInBundle = false }

    buildTypes {
        debug { isMinifyEnabled = false }
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Kav's own key, as Kav's release build uses: PayBridge only answers an app signed by it.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("com.google.zxing:core:3.5.4")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
