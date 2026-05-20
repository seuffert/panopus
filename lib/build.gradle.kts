import com.diffplug.gradle.spotless.SpotlessExtension

plugins {
    // Apply the java-library plugin for API and implementation separation.
    `java-library`
    alias(libs.plugins.spotless)
}

group = providers.gradleProperty("group").get()
version = providers.gradleProperty("version").get()

repositories {
    // Use Maven Central for resolving dependencies.
    mavenCentral()
}

dependencies {
}

// ---------------------------------------------------------------------------
// Spotless (formatting)
// ---------------------------------------------------------------------------
configure<SpotlessExtension> {
    java {
        // google-java-format AOSP style: 4-space indent, 100-char line limit
        // Version pinned explicitly for JDK 25 compatibility
        googleJavaFormat("1.27.0").aosp()
        // Never reformat jextract-generated bindings
        targetExclude("**/internal/OpusLib.java", "**/internal/OpusLib\$shared.java")
    }
}


tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-Werror")
}

tasks.withType<Javadoc> {
    (options as StandardJavadocDocletOptions).apply {
        // -Xdoclint/package:[-]<packages>
        // Note: ".*" suffix means only sub-packages, NOT the package itself.
        // Use both "pkg" and "pkg.*" to cover the package and all sub-packages.
        addBooleanOption(
            "Xdoclint/package:-org.seuffert.panopus.internal,-org.seuffert.panopus.internal.*",
            true
        )
        // Keep internal out of the generated HTML output
        addStringOption("exclude", "org.seuffert.panopus.internal")
    }
}

testing {
    suites {
        // Configure the built-in test suite
        val test = named<JvmTestSuite>("test") {
            // Use JUnit Jupiter (JUnit 6) test framework
            useJUnitJupiter("6.0.3")
            targets {
                all {
                    testTask.configure {
                        jvmArgs("--enable-native-access=ALL-UNNAMED")
                    }
                }
            }
        }
    }
}

// Apply a specific Java toolchain to ease working on different environments.
java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}
