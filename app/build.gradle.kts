import com.diffplug.spotless.kotlin.KtfmtStep.TrailingCommaManagementStrategy
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.spotless)
    signing
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation(libs.json)
    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)

    implementation(libs.androidx.ktx)
    implementation(libs.runtime.ktx)
    implementation(libs.splash.screen)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.sqlcipher)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.preview)
    implementation(libs.compose.ui.tooling)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.sqlite)
}

android {
    namespace = "com.copynote.app"
    compileSdk = 37

    val releaseRepository =
        providers.gradleProperty("release.repository").orElse("skynight137/copy-note").get().trim()
    require(releaseRepository.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))) {
        "release.repository must use the OWNER/REPOSITORY format"
    }
    val releaseChannel =
        if (version.toString().substringBefore('+').contains('-')) "development" else "stable"
    val releaseRepositoryUrl = "https://github.com/$releaseRepository"
    val releasePageUrl = "$releaseRepositoryUrl/releases"

    defaultConfig {
        applicationId = "com.copynote.app"
        minSdk = 26
        targetSdk = 37
        versionName = version.toString()
        versionCode = 1
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true
        buildConfigField(
            "String",
            "RELEASE_PAGE_URL",
            "\"${releasePageUrl.replace("\\", "\\\\").replace("\"", "\\\"")}\"",
        )
        buildConfigField("String", "RELEASE_CHANNEL", "\"$releaseChannel\"")
        val releaseSigningPublicKey =
            providers.gradleProperty("releaseSigningPublicKeyB64").orElse("").get().trim()
        val releaseSigningKeyFingerprint =
            providers.gradleProperty("releaseSigningKeyFingerprint").orElse("").get().trim()
        buildConfigField(
            "String",
            "RELEASE_SIGNING_PUBLIC_KEY_B64",
            "\"${releaseSigningPublicKey.replace("\\", "\\\\").replace("\"", "\\\"")}\"",
        )
        buildConfigField(
            "String",
            "RELEASE_SIGNING_KEY_FINGERPRINT",
            "\"${releaseSigningKeyFingerprint.replace("\\", "\\\\").replace("\"", "\\\"")}\"",
        )
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            buildConfigField("String", "RELEASE_CHANNEL", "\"development\"")
        }

        release {
            if (!project.hasProperty("noProguard")) {
                isMinifyEnabled = true
                isShrinkResources = true
                proguardFiles(
                    getDefaultProguardFile("proguard-android-optimize.txt"),
                    "proguard-rules.pro",
                )
            }

            val keystoreFile = file("keystore.jks")
            signingConfig =
                signingConfigs.create("release") {
                    storeFile = keystoreFile
                    storePassword = System.getenv("KEYSTORE_PASSWORD")
                    keyAlias = System.getenv("KEYSTORE_ENTRY_ALIAS")
                    keyPassword = System.getenv("KEYSTORE_ENTRY_PASSWORD")
                }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_24
        targetCompatibility = JavaVersion.VERSION_24
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            isReturnDefaultValues = true
        }
    }

    lint {
        abortOnError = true
    }
}

base.archivesName.set(rootProject.name)

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_24
    }
}

spotless {
    kotlin {
        target("**/*.kt")
        targetExclude("**/build/**/*.kt")
        // Pin trailing-comma handling: Spotless's bundled ktfmt defaults
        // to COMPLETE (adds a trailing comma after a lone multiline
        // argument), which the ktfmt CLI does not reproduce, so local
        // formatting could never match CI. ONLY_ADD matches the CLI.
        ktfmt().kotlinlangStyle().configure {
            it.setTrailingCommaManagementStrategy(TrailingCommaManagementStrategy.ONLY_ADD)
        }
    }
    kotlinGradle {
        target("**/*.kts")
        targetExclude("**/build/**/*.kts")
        // Pin trailing-comma handling: Spotless's bundled ktfmt defaults
        // to COMPLETE (adds a trailing comma after a lone multiline
        // argument), which the ktfmt CLI does not reproduce, so local
        // formatting could never match CI. ONLY_ADD matches the CLI.
        ktfmt().kotlinlangStyle().configure {
            it.setTrailingCommaManagementStrategy(TrailingCommaManagementStrategy.ONLY_ADD)
        }
    }
    // Beyond Kotlin/Gradle-DSL: every other tracked file type, kept to
    // trailing-whitespace + final-newline hygiene rather than a full
    // reformat. Tried Spotless's real formatters first (Jackson for
    // JSON/YAML, eclipseWtp for XML) and reverted them — Jackson
    // re-serializes from a parsed model, so it silently deletes every
    // YAML/JSON comment, and eclipseWtp's default profile flattens
    // AndroidManifest.xml's hand-indented structure onto one
    // attribute-per-line with no indent. Both made the repo look worse,
    // not better, so whitespace-only it is: always safe, still a visible
    // cleanup.
    format("misc") {
        target(
            "*.json",
            ".github/**/*.yml",
            "app/src/**/*.xml",
            "*.md",
            "*.gitignore",
            "*.properties",
            "*.sh",
        )
        targetExclude("package-lock.json", "CHANGELOG.md")
        trimTrailingWhitespace()
        endWithNewline()
    }
}
