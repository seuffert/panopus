import com.diffplug.gradle.spotless.SpotlessExtension
import net.ltgt.gradle.errorprone.CheckSeverity
import net.ltgt.gradle.errorprone.errorprone

plugins {
    // Apply the java-library plugin for API and implementation separation.
    `java-library`
    checkstyle
    pmd
    alias(libs.plugins.errorprone)
    alias(libs.plugins.spotbugs)
    alias(libs.plugins.spotless)
    alias(libs.plugins.vanniktech.publish)
}

group = providers.gradleProperty("group").get()
version = providers.gradleProperty("version").get()

repositories {
    // Use Maven Central for resolving dependencies.
    mavenCentral()
}

dependencies {
    errorprone(libs.errorprone.core)
    errorprone(libs.nullaway)
}

// ---------------------------------------------------------------------------
// Spotless (formatting)
// ---------------------------------------------------------------------------
configure<SpotlessExtension> {
    java {
        // google-java-format AOSP style: 4-space indent, 100-char line limit
        // Version pinned explicitly for JDK 25 compatibility
        googleJavaFormat("2.0.0").aosp()
        // Never reformat jextract-generated bindings
        targetExclude("**/internal/OpusLib.java", "**/internal/OpusLib\$shared.java")
    }
}


// ---------------------------------------------------------------------------
// Checkstyle (style / code-quality rules)
// ---------------------------------------------------------------------------
checkstyle {
    toolVersion = libs.versions.checkstyle.get()
    configFile = rootProject.file("config/checkstyle/checkstyle.xml")
    isIgnoreFailures = false
}

tasks.withType<Checkstyle>().configureEach {
    // Skip jextract-generated bindings and module declarations (ANTLR grammar limitation)
    exclude("**/internal/**")
    exclude("module-info.java")
}


// ---------------------------------------------------------------------------
// SpotBugs (bytecode bug patterns)
// ---------------------------------------------------------------------------
// Resolve version outside the spotbugs{} block — libs accessor can't be called inside DSL lambdas
val spotbugsToolVersion = libs.versions.spotbugs.tool.get()

spotbugs {
    toolVersion.set(spotbugsToolVersion)
    excludeFilter.set(rootProject.file("config/spotbugs/exclude.xml"))
    ignoreFailures.set(false)
}

tasks.withType<com.github.spotbugs.snom.SpotBugsTask>().configureEach {
    // internal package is excluded via config/spotbugs/exclude.xml
    reports.create("html") { required.set(true) }
    reports.create("xml") { required.set(true) }
}


// ---------------------------------------------------------------------------
// PMD (static source analysis)
// ---------------------------------------------------------------------------
pmd {
    toolVersion = libs.versions.pmd.get()
    ruleSets = emptyList()
    ruleSetFiles = files(rootProject.file("config/pmd/pmd-ruleset.xml"))
    isConsoleOutput = true
    isIgnoreFailures = false
}

tasks.withType<Pmd>().configureEach {
    // Skip jextract-generated bindings and module declarations
    exclude("**/internal/**")
    exclude("module-info.java")
    // Put the toolchain's jrt-fs.jar on PMD's auxclasspath so it does not warn about guessing it
    val toolchainJrtFs =
        javaToolchains.launcherFor(java.toolchain).map {
            it.metadata.installationPath.file("lib/jrt-fs.jar")
        }
    classpath = classpath?.plus(files(toolchainJrtFs)) ?: files(toolchainJrtFs)
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-Werror")
    // Error Prone + NullAway
    options.errorprone {
        // NullAway: null-safety violations are errors
        check("NullAway", CheckSeverity.ERROR)
        option("NullAway:AnnotatedPackages", "org.seuffert.panopus")
        // Skip jextract-generated bindings — no null annotations there
        excludedPaths.set(".*/org/seuffert/panopus/internal/.*")
        // byte[][] record component is an intentional public API choice
        check("ArrayRecordComponent", CheckSeverity.OFF)
    }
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


// ---------------------------------------------------------------------------
// Maven Central publishing
// ---------------------------------------------------------------------------
mavenPublishing {
    publishToMavenCentral()
    signAllPublications()

    coordinates(group.toString(), "panopus", version.toString())

    pom {
        name.set("panopus")
        description.set("High-level Java bindings for libopus via the JDK Panama FFM API")
        inceptionYear.set("2025")
        url.set("https://gitlab.com/org.seuffert/panopus")
        licenses {
            license {
                name.set("Apache-2.0")
                url.set("https://www.apache.org/licenses/LICENSE-2.0")
                distribution.set("https://www.apache.org/licenses/LICENSE-2.0")
            }
        }
        developers {
            developer {
                id.set("seuffert")
                name.set("seuffert")
                url.set("https://gitlab.com/org.seuffert")
            }
        }
        scm {
            url.set("https://gitlab.com/org.seuffert/panopus")
            connection.set("scm:git:https://gitlab.com/org.seuffert/panopus.git")
            developerConnection.set("scm:git:https://gitlab.com/org.seuffert/panopus.git")
        }
    }
}
