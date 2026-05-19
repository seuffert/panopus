plugins {
    // Apply the java-library plugin for API and implementation separation.
    `java-library`
}

group = providers.gradleProperty("group").get()
version = providers.gradleProperty("version").get()

repositories {
    // Use Maven Central for resolving dependencies.
    mavenCentral()
}

dependencies {
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-Werror")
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
