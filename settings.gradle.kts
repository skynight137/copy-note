pluginManagement {
    repositories {
        mavenLocal()
        mavenCentral()
        google()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenLocal()
        mavenCentral()
        google()
    }
}

rootProject.name = "CopyNote"
include(":app")

// The Gradle plugins (AGP, Kotlin, Spotless) drag in old transitive
// versions of netty, bouncycastle and friends on the buildscript
// classpath — none of them are declared by this project or shipped in
// the APK, but Dependabot flags them (53 alerts) and the build does run
// this code. Force every configuration (buildscript and project — AGP
// also resolves some of these into lint/tooling configurations) to the
// first patched versions until the plugins themselves catch up.
// Revisit when plugin updates make these pins no-ops.
gradle.beforeProject {
    val patchedTransitives =
        arrayOf(
            "io.netty:netty-buffer:4.1.137.Final",
            "io.netty:netty-codec:4.1.137.Final",
            "io.netty:netty-codec-http:4.1.137.Final",
            "io.netty:netty-codec-http2:4.1.137.Final",
            "io.netty:netty-codec-socks:4.1.137.Final",
            "io.netty:netty-common:4.1.137.Final",
            "io.netty:netty-handler:4.1.137.Final",
            "io.netty:netty-handler-proxy:4.1.137.Final",
            "io.netty:netty-resolver:4.1.137.Final",
            "io.netty:netty-transport:4.1.137.Final",
            "io.netty:netty-transport-native-unix-common:4.1.137.Final",
            "org.bouncycastle:bcpkix-jdk18on:1.85",
            "org.bouncycastle:bcprov-jdk18on:1.85",
            "org.bouncycastle:bcutil-jdk18on:1.85",
            "com.google.guava:guava:33.7.2-jre",
            "org.bitbucket.b_c:jose4j:0.9.6",
            "org.jdom:jdom2:2.0.6.1",
            "org.apache.commons:commons-lang3:3.18.0",
            "org.apache.httpcomponents:httpclient:4.5.14",
        )
    buildscript.configurations.configureEach {
        resolutionStrategy { force(*patchedTransitives) }
    }
    configurations.configureEach {
        resolutionStrategy { force(*patchedTransitives) }
    }
}
