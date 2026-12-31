import java.lang.reflect.Modifier
import java.net.URLClassLoader
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Release signing is driven by a repo-root keystore.properties (written by the Release workflow
// from repo secrets, or created locally for a signed build). Absent it, release builds are
// unsigned and debug builds are unaffected.
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) keystorePropertiesFile.inputStream().use { load(it) }
}

// Only the GitHub flavor talks to the gallery. Both settings are public build inputs;
// an empty URL leaves Community offline. No database or server credential belongs in an APK.
val localProperties = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun communityValue(property: String, env: String): String =
    (providers.gradleProperty(property).orNull
        ?: localProperties.getProperty(property)
        ?: System.getenv(env)
        ?: "").trim().also { value ->
        require(value.none { it.isISOControl() || it == '"' || it == '\\' }) { "Invalid characters in $property" }
    }

android {
    namespace = "space.linuxct.glyphworks"
    compileSdk = 37

    defaultConfig {
        applicationId = "space.linuxct.glyphworks"
        minSdk = 33
        targetSdk = 37
        versionCode = 45
        versionName = "4.1.0"
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            create("release") {
                // storeFile is resolved against the repo root, where the workflow writes keystore.jks
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    // ---------- distribution flavours ----------
    //
    // The Play build excludes the design and toy assistant and update checker from the APK.
    // Their code and strings belong only to the GitHub source set, not behind a
    // runtime switch. Weather is a common feature from 3.3.0 onward, so INTERNET
    // is now in the common manifest and both flavours disclose weather requests.
    // Store declarations must describe the actual data flows of the built version.
    //
    // So `ai/`, `core/ai/`, `update/` and the three AI dialogs live in
    // `src/github/`, never in `src/main/`, and the two flavours agree only on a
    // seam — see `ui/OptionalFeatures.kt`, which exists twice with identical
    // signatures. Nothing checks that the two agree except building both, which
    // is why CI does.
    //
    // AGP names variants <flavour><BuildType>: githubDebug, githubRelease,
    // playDebug, playRelease. `github` is the default for local work.
    flavorDimensions += "distribution"
    productFlavors {
        create("github") {
            dimension = "distribution"
            isDefault = true
            buildConfigField("String", "GALLERY_URL", "\"${communityValue("glyphworks.galleryUrl", "GLYPHWORKS_GALLERY_URL")}\"")
            // Optional public site key. The matching secret belongs only on the backend.
            val siteKey = communityValue("glyphworks.turnstileSiteKey", "GLYPHWORKS_TURNSTILE_SITE_KEY")
            require(siteKey.isEmpty() || siteKey.matches(Regex("[0-9A-Za-z_-]{8,64}"))) {
                "Invalid GLYPHWORKS_TURNSTILE_SITE_KEY. Use the public Sitekey from the Cloudflare widget, or leave it empty for a gallery without Turnstile."
            }
            buildConfigField("String", "TURNSTILE_SITE_KEY", "\"$siteKey\"")
        }
        create("play") {
            dimension = "distribution"
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    lint {
        // AGP 8.9's bundled lint crashes inside this Compose UI detector
        // (NoClassDefFoundError in ReturnFromAwaitPointerEventScopeDetector) —
        // a tooling version mismatch, not a code issue. Disable just that check.
        disable += "ReturnFromAwaitPointerEventScope"
    }
}

kotlin {
    jvmToolchain(17)
}

// Public on the device's Java class does not necessarily mean public in the Android SDK.
// Record names from the compile SDK stubs, never values. The phone still supplies the
// service registry, available overloads and return types through AndroidToyRead.members.
abstract class AndroidReadCatalog : DefaultTask() {
    @get:Classpath abstract val bootClasspath: ConfigurableFileCollection
    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction
    fun generate() {
        val roots = listOf(
            "app.ActivityManager", "app.AlarmManager", "app.GameManager", "app.KeyguardManager",
            "app.NotificationManager", "app.UiModeManager", "app.usage.UsageStatsManager",
            "bluetooth.BluetoothManager", "bluetooth.BluetoothAdapter", "content.res.Configuration",
            "hardware.ConsumerIrManager", "hardware.SensorManager", "hardware.Sensor",
            "hardware.display.DisplayManager", "hardware.input.InputManager", "location.LocationManager",
            "media.AudioManager", "media.AudioDeviceInfo", "media.Spatializer",
            "net.ConnectivityManager", "net.NetworkCapabilities", "net.wifi.WifiManager", "net.wifi.WifiInfo",
            "net.wifi.aware.WifiAwareManager", "net.wifi.p2p.WifiP2pManager", "net.wifi.rtt.WifiRttManager",
            "nfc.NfcManager", "nfc.NfcAdapter", "os.BatteryManager", "os.PowerManager",
            "os.Build", "os.Build\$VERSION", "os.Build\$VERSION_CODES", "os.UserManager",
            "os.Vibrator", "os.VibratorManager", "telecom.TelecomManager", "telephony.TelephonyManager",
            "telephony.ServiceState", "telephony.SignalStrength", "telephony.SubscriptionManager",
            "view.Display", "view.WindowManager", "view.accessibility.AccessibilityManager",
            "view.accessibility.CaptioningManager", "view.inputmethod.InputMethodManager",
        )
        // Only expand a useful, bounded set of no-argument results, one level deep.
        val expand = setOf(
            "android.app.AlarmManager\$AlarmClockInfo", "android.bluetooth.BluetoothAdapter",
            "android.media.AudioDeviceInfo", "android.media.Spatializer", "android.net.NetworkInfo",
            "android.net.wifi.WifiInfo", "android.nfc.NfcAdapter", "android.os.Vibrator",
            "android.telephony.ServiceState", "android.telephony.SignalStrength", "android.view.Display",
            "android.view.WindowMetrics", "java.time.Duration", "java.time.LocalTime",
        )
        val urls = bootClasspath.files.map { it.toURI().toURL() }.toTypedArray()
        URLClassLoader(urls, ClassLoader.getPlatformClassLoader()).use { sdk ->
            output.file("android-reads.txt").get().asFile.bufferedWriter().use { out ->
                fun writeScope(prefix: String, type: Class<*>, root: Boolean) {
                    val names = sortedSetOf<String>()
                    if (root) for (field in type.fields) {
                        if (Modifier.isStatic(field.modifiers)) names.add(field.name)
                    }
                    for (method in type.methods) {
                        if (Modifier.isStatic(method.modifiers) || method.isSynthetic) continue
                        when {
                            method.parameterCount == 0 -> {
                                names.add(method.name)
                                if (root && method.returnType.name in expand) {
                                    writeScope("$prefix.${method.name}", method.returnType, false)
                                }
                            }
                            method.parameterCount == 1 && method.parameterTypes[0] == Integer.TYPE ->
                                names.add("${method.name}(int)")
                        }
                    }
                    out.appendLine("$prefix ${names.joinToString(" ")}")
                }
                for (root in roots) {
                    val type = sdk.loadClass("android.$root")
                    writeScope(type.name, type, true)
                }
            }
        }
    }
}

androidComponents {
    val androidClasspath = sdkComponents.bootClasspath
    onVariants { variant ->
        val catalog = tasks.register<AndroidReadCatalog>("generate${variant.name.replaceFirstChar { it.uppercase() }}AndroidReads") {
            bootClasspath.from(androidClasspath)
        }
        variant.sources.assets?.addGeneratedSourceDirectory(catalog, AndroidReadCatalog::output)
    }
}

// ToySelectorRenderTest runs API 35 on Robolectric 4.17. Resolve its instrumented
// SDK through Gradle so the test JVM doesn't download a second copy from Maven.
val robolectricSdk = configurations.create("robolectricSdk") {
    isCanBeConsumed = false
    isTransitive = false
}

dependencies {
    implementation(files("libs/glyph-matrix-sdk-2.0.aar"))
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("com.google.android.material:material:1.14.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    // 1.5.0-alpha23 is the first release exposing MotionScheme / MaterialTheme's
    // motionScheme parameter as public API (both were internal in 1.4.0), which
    // is what lets the app use MD3's real expressive springs instead of copying
    // token values. It pulls Compose 1.12.0-alpha03 transitively.
    implementation("androidx.compose.material3:material3:1.5.0-alpha29")
    // AnimatedContent lives in the non-core animation artifact, which material3
    // does NOT depend on (verified in the POMs of both 1.4.0 and 1.5.0-alpha23).
    implementation("androidx.compose.animation:animation:1.12.1")
    implementation("androidx.compose.material:material-icons-core:1.7.8")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    // WorkManager exists for ONE thing: the update checker's daily job. The Play
    // build has no update checker, so it does not get the library either —
    // `implementation` would leave it in that APK doing nothing, and `App`'s
    // `Configuration.Provider` (plus the manifest's WorkManagerInitializer
    // removal, which exists for Direct Boot) is github-only for the same reason.
    "githubImplementation"("androidx.work:work-runtime-ktx:2.10.0")
    // The design format is a published interchange format. Use a typed decoder for
    // untrusted files. The compiler plugin, unlike the runtime, tracks Kotlin.
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    // Local Compose renders use Android's native graphics without a phone or emulator.
    testImplementation("org.robolectric:robolectric:4.17")
    add(robolectricSdk.name, "org.robolectric:android-all-instrumented:15-robolectric-13954326-i7")
    testImplementation("androidx.compose.ui:ui-test-junit4:1.12.1")
}

tasks.withType<Test>().configureEach {
    if (name == "testGithubDebugUnitTest" || name == "testGithubReleaseUnitTest") {
        val gallery = providers.environmentVariable("GLYPHWORKS_TEST_GALLERY_URL").orElse("")
        inputs.property("integrationGalleryUrl", gallery)
        // A live service is external state: never reuse a previous result when explicitly requested.
        outputs.upToDateWhen { gallery.get().isEmpty() }
        outputs.doNotCacheIf("Uses a live gallery") { gallery.get().isNotEmpty() }
    }
    inputs.files(robolectricSdk).withPathSensitivity(PathSensitivity.NONE)
    val sdkDirectory = robolectricSdk.elements.map { it.single().asFile.parent }
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf("-Drobolectric.dependency.dir=${sdkDirectory.get()}")
    })
    systemProperty("updateGoldens", System.getProperty("updateGoldens") ?: "false")
    // Optional, locally extracted device font; it is never bundled with the app or tests.
    System.getProperty("selectorHeadlineFont")?.let { systemProperty("selectorHeadlineFont", it) }
}
