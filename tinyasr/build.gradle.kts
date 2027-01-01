plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.jetbrains.kotlin.android)
    `maven-publish`
}

group = providers.gradleProperty("GROUP").get()
version = providers.gradleProperty("VERSION_NAME").get()

android {
    namespace = "com.saitawngpha.tinyasr"
    compileSdk = 36
    ndkVersion = "29.0.13113456"

    defaultConfig {
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            // Phones use arm64-v8a; x86_64 is for emulators. Keep in step with scripts/build-rust.sh.
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DCMAKE_BUILD_TYPE=Release", "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        jvmToolchain(17)
    }

    publishing {
        singleVariant("release") { withSourcesJar() }
    }
}

dependencies {
    api(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.annotation)

    testImplementation(libs.junit)
    // The real org.json: android.jar's copy only throws in unit tests.
    testImplementation(libs.org.json)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}

// The Rust library is not part of the project: the script checks out the commit in TINYASR_COMMIT and builds it.
// Skipped when build/rust already holds that commit (CI builds it in its own step; set -PskipRust to never run it).
val buildRust by tasks.registering(Exec::class) {
    val script = rootProject.file("scripts/build-rust.sh")
    val pin = rootProject.file("TINYASR_COMMIT")
    val out = rootProject.layout.projectDirectory.dir("build/rust")
    inputs.files(script, pin)
    outputs.dir(out)
    val skip = project.hasProperty("skipRust")
    onlyIf {
        val built = out.file(".commit").asFile
        !skip && !(built.exists() && built.readText().trim() == pin.readText().trim())
    }
    commandLine("bash", script.path)
}
tasks.matching { it.name.startsWith("configureCMake") }.configureEach { dependsOn(buildRust) }

publishing {
    publications {
        register<MavenPublication>("release") {
            artifactId = "tinyasr"
            afterEvaluate { from(components["release"]) }
            pom {
                name.set("TinyASR for Android")
                description.set("Offline speech recognition on Android: dkaraush/tinyasr with a Kotlin API.")
                licenses {
                    license {
                        name.set("Apache-2.0")
                        url.set("https://www.apache.org/licenses/LICENSE-2.0")
                    }
                }
            }
        }
    }
    repositories {
        // The Release workflow pushes this folder to the repository's `maven` branch.
        maven {
            name = "local"
            url = uri(rootProject.layout.buildDirectory.dir("maven"))
        }
    }
}
