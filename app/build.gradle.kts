plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.google.services)
    alias(libs.plugins.firebase.crashlytics)
}

android {
    namespace = "com.airgf.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.airgf.app"
        minSdk = 26
        targetSdk = 36
        versionCode = System.getenv("ANDROID_VERSION_CODE")?.toIntOrNull() ?: 5
        versionName = System.getenv("ANDROID_VERSION_NAME") ?: "1.0.4"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"


        fun resolveSecret(envKey: String, propsKey: String): String {
            val fromEnv = System.getenv(envKey) ?: ""
            if (fromEnv.isNotEmpty()) return fromEnv
            val propsFile = rootProject.file("local.properties")
            var value = ""
            if (propsFile.exists()) {
                propsFile.forEachLine { line ->
                    val trimmed = line.trim()
                    if (trimmed.startsWith("$propsKey=")) {
                        value = trimmed.removePrefix("$propsKey=").trim()
                    }
                }
            }
            return value
        }

        val admobAppId = resolveSecret("ADMOB_APP_ID", "admob.app.id")
        val admobBannerUnitId = resolveSecret("ADMOB_BANNER_UNIT_ID", "admob.banner.unit.id")
        val admobInterstitialUnitId = resolveSecret("ADMOB_INTERSTITIAL_UNIT_ID", "admob.interstitial.unit.id")
        val admobRewardedUnitId = resolveSecret("ADMOB_REWARDED_UNIT_ID", "admob.rewarded.unit.id")

        buildConfigField("String", "ADMOB_BANNER_UNIT_ID", "\"$admobBannerUnitId\"")
        buildConfigField("String", "ADMOB_INTERSTITIAL_UNIT_ID", "\"$admobInterstitialUnitId\"")
        buildConfigField("String", "ADMOB_REWARDED_UNIT_ID", "\"$admobRewardedUnitId\"")

        manifestPlaceholders["admobAppId"] = admobAppId

        val reportEndpoint = resolveSecret("AIRGF_REPORT_ENDPOINT", "airgf.report.endpoint")
        buildConfigField("String", "REPORT_ENDPOINT", "\"$reportEndpoint\"")
    }

    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("KEYSTORE_PATH")
            if (keystorePath != null) {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            val keystorePath = System.getenv("KEYSTORE_PATH")
            if (keystorePath != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
        // LiteRT-LM 0.21.0 carries Kotlin 2.4 metadata; AI Edge Gallery
        // (same Kotlin 2.2.21) builds it exactly this way.
        freeCompilerArgs += "-Xskip-metadata-version-check"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.incremental", "true")
    arg("room.generateKotlin", "true")
}

configurations.all {
    // Hilt's metadata reader must understand LiteRT-LM 0.21.0's Kotlin 2.4
    // metadata. Hilt 2.60.1 would also work but demands AGP 9; this is
    // Google's documented alternative and Gallery forces the same version.
    resolutionStrategy.force("org.jetbrains.kotlin:kotlin-metadata-jvm:2.4.0")
    exclude(group = "com.google.protobuf", module = "protobuf-javalite")
    exclude(group = "com.google.firebase", module = "protolite-well-known-types")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)

    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    implementation(libs.androidx.navigation.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)

    implementation(libs.androidx.work.runtime.ktx)

    implementation(libs.litertlm.android)
    ksp("org.jetbrains.kotlin:kotlin-metadata-jvm:2.4.0")
    annotationProcessor("org.jetbrains.kotlin:kotlin-metadata-jvm:2.4.0")
    // LiteRT-LM's Android binary calls SendChannel.close$default.
    // That bridge is present in coroutine 1.11 but absent from the 1.10 dependency graph.
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0") {
        version { strictly("1.11.0") }
    }
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0") {
        version { strictly("1.11.0") }
    }

    implementation(libs.okhttp)

    implementation(libs.mediapipe.tasks.vision) {
        exclude(group = "com.google.protobuf", module = "protobuf-javalite")
    }
    implementation("com.google.protobuf:protobuf-java:4.26.1")

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)

    implementation(libs.sceneview)

    implementation(libs.coil.compose)
    implementation(libs.mlkit.genai.image.description)

    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(libs.kotlinx.serialization.json)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.crashlytics)
    implementation(libs.firebase.perf)
    implementation(libs.firebase.analytics)

    implementation(libs.play.services.ads)
    implementation(libs.user.messaging.platform)
    implementation(libs.billing.ktx)

    testImplementation(libs.junit4)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.uiautomator)
}

// --- Avatar asset guard -----------------------------------------------------
// The bundled companion GLBs live in Git LFS. A checkout without LFS leaves
// 132-byte pointer files that package cleanly and only fail on device
// ("Unable to parse glTF file" -> placeholder card). Fail the build instead.
// Keep this map in sync with VisualTemplate's releaseEligible entries.
val bundledAvatarModels = mapOf(
    "maya.glb" to 8_571_204L,
    "nia.glb" to 8_751_964L,
    "sora.glb" to 27_951_440L,
    "leo.glb" to 11_210_124L,
    "marcus.glb" to 10_008_632L,
    "kai.glb" to 7_255_732L,
)

val verifyAvatarModels by tasks.registering {
    description = "Fails if any bundled avatar GLB is a Git LFS pointer, missing, or the wrong size."
    val modelsDir = layout.projectDirectory.dir("src/main/assets/models")
    inputs.dir(modelsDir)
    doLast {
        val problems = mutableListOf<String>()
        bundledAvatarModels.forEach { (name, expectedSize) ->
            val file = modelsDir.file(name).asFile
            when {
                !file.isFile -> problems += "$name is missing"
                file.length() < 1024 && file.readText().startsWith("version https://git-lfs.github.com") ->
                    problems += "$name is a Git LFS pointer (${file.length()} bytes), not a model. Run: git lfs pull -I \"app/src/main/assets/models/*.glb\""
                file.length() != expectedSize ->
                    problems += "$name is ${file.length()} bytes, expected $expectedSize (truncated fetch, or update bundledAvatarModels + VisualTemplate together)"
                file.inputStream().use { it.readNBytes(4).decodeToString() } != "glTF" ->
                    problems += "$name does not start with the glTF magic bytes"
            }
        }
        // Nothing else heavy may ride along: unreachable models once added
        // ~250 MB of dead weight to this bundle.
        modelsDir.asFile.listFiles { f -> f.extension == "glb" && f.name !in bundledAvatarModels }
            ?.forEach { problems += "${it.name} is bundled but is not a release companion; remove it or add it to bundledAvatarModels" }
        if (problems.isNotEmpty()) {
            throw GradleException(
                "Bundled avatar models are not shippable:\n" + problems.joinToString("\n") { "  - $it" },
            )
        }
    }
}

tasks.configureEach {
    if (name.startsWith("merge") && name.endsWith("Assets")) {
        dependsOn(verifyAvatarModels)
    }
}
