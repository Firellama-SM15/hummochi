plugins {
    kotlin("jvm") version "2.4.10"
    id("org.jetbrains.compose") version "1.12.2"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.10"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.4.10"
}

group = "com.dd3boh.outertune"
version = "0.1.0"

repositories {
    mavenCentral()
    google()
    maven(url = "https://jitpack.io")   // NewPipeExtractor (YouTube extraction) lives here
}

dependencies {
    // YouTube Music API (ported as-is from OuterTune — pure Kotlin)
    implementation(project(":innertube"))
    implementation(project(":material-color"))

    // Compose UI (JetBrains multiplatform build — desktop)
    implementation(compose.runtime)
    implementation(compose.foundation)
    implementation(compose.material3)
    // only the core icons; the 8 others are copied into ui/AppIcons.kt (saves 36 MB)
    implementation("org.jetbrains.compose.material:material-icons-core:1.7.3")
    implementation(compose.desktop.currentOs)

    // Image loading (Coil 3 — multiplatform, loads thumbnails over HTTP)
    implementation("io.coil-kt.coil3:coil-compose:3.2.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.2.0")

    // Coroutines / flows (same as Android app)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    // JSON parsing for mpv IPC events
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    testImplementation("junit:junit:4.13.2")
    // SQLite (Phase 4 persistence) — plain JDBC, works identically on macOS/Windows/Linux
    implementation("org.xerial:sqlite-jdbc:3.47.2.0")
    // silence sqlite-jdbc's SLF4J "no provider" warning
    implementation("org.slf4j:slf4j-nop:2.0.17")
}

kotlin {
    jvmToolchain(21)
}

// macOS only: the media-key helper (native/MediaControls.swift), shipped inside the app
val isMac = System.getProperty("os.name").startsWith("Mac")
val appResources = layout.buildDirectory.dir("app-resources")
val buildMediaHelper by tasks.registering(Exec::class) {
    onlyIf { isMac }
    val source = layout.projectDirectory.file("native/MediaControls.swift")
    val output = appResources.map { it.file("macos/outertune-media") }
    inputs.file(source)
    outputs.file(output)
    doFirst { output.get().asFile.parentFile.mkdirs() }
    commandLine("swiftc", "-O", "-target", "arm64-apple-macos12.0", source.asFile.absolutePath, "-o", output.get().asFile.absolutePath)
}
tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(buildMediaHelper) }
// packaging drops the "can run" permission from resource files: put it back
tasks.matching { it.name == "createDistributable" }.configureEach {
    val apps = layout.buildDirectory.dir("compose/binaries")
    doLast {
        apps.get().asFile.walkTopDown().filter { it.name == "outertune-media" }.forEach { it.setExecutable(true, false) }
    }
}

compose.desktop {
    application {
        mainClass = "com.dd3boh.outertune.desktop.MainKt"
        // Memory: the default lets the JVM grow to a quarter of the computer's memory
        // and G1 keeps what it grows. The app's heap is ~30-60 MB in use, so: a simple
        // collector that hands memory back, and a ceiling far above real use.
        jvmArgs += listOf(
            "-XX:+UseSerialGC",
            "-Xms32m",
            "-Xmx512m",
            "-XX:MinHeapFreeRatio=10",
            "-XX:MaxHeapFreeRatio=30",
            // Most of the app's memory is the graphics card's cache of drawn pictures,
            // which Skia lets grow to 256 MB. A smaller cache only means redrawing
            // some covers again.
            "-Dskiko.gpu.resourceCacheLimit=64M",
        )

        nativeDistributions {
            appResourcesRootDir.set(appResources)
            targetFormats(
                org.jetbrains.compose.desktop.application.dsl.TargetFormat.Dmg,
                org.jetbrains.compose.desktop.application.dsl.TargetFormat.Msi,
                org.jetbrains.compose.desktop.application.dsl.TargetFormat.Deb
            )
            packageName = "Hummochi"
            packageVersion = "1.1.1" // jpackage: macOS rejects versions starting with 0
            description = "Hummochi — an unofficial desktop music player for YouTube Music, based on OuterTune"
            copyright = "GPL-3.0 — based on OuterTune by DD3Boh and contributors"
            vendor = "Hummochi"

            macOS {
                iconFile.set(project.file("icons/Hummochi.icns"))
                bundleID = "com.hummochi.desktop"
                minimumSystemVersion = "12.0"
            }
            windows {
                iconFile.set(project.file("icons/icon-1024.png"))
            }
            linux {
                iconFile.set(project.file("icons/icon-1024.png"))
            }

            // The auto-detector misses modules loaded via ServiceLoader/reflection —
            // WITHOUT THESE the packaged app has NO database (writes silently die).
            modules("java.sql", "java.naming", "jdk.unsupported", "java.management", "java.net.http")
        }
    }
}
