import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.spotless)
    signing
}

dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.json)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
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
    // Preview/tooling are debug-only: no @Preview in main sources, and
    // they must not ship in the release APK.
    debugImplementation(libs.compose.ui.preview)
    debugImplementation(libs.compose.ui.tooling)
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
        // Derive versionCode from the semver core (1.1.5 -> 1001005) so
        // every release is a strictly newer install than the previous
        // one; prereleases share the code of their target stable.
        val versionParts = version.toString().substringBefore('-').substringBefore('+').split('.')
        require(versionParts.size == 3 && versionParts.all { it.toIntOrNull() != null }) {
            "version must be semver MAJOR.MINOR.PATCH, was: $version"
        }
        versionCode =
            versionParts[0].toInt() * 1_000_000 +
                versionParts[1].toInt() * 1_000 +
                versionParts[2].toInt()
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
        // Pin the ktfmt version: Spotless's bundled default is older and
        // formats trailing commas differently from the current ktfmt CLI,
        // so local formatting could never match CI. Bump together with
        // the CLI used locally.
        ktfmt("0.64").kotlinlangStyle()
    }
    kotlinGradle {
        target("**/*.kts")
        targetExclude("**/build/**/*.kts")
        // Pin the ktfmt version: Spotless's bundled default is older and
        // formats trailing commas differently from the current ktfmt CLI,
        // so local formatting could never match CI. Bump together with
        // the CLI used locally.
        ktfmt("0.64").kotlinlangStyle()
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
