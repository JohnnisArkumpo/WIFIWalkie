import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm")
    application
}

// Names the download, such as wifi-walkie-0.2.0.zip. Keep it the same as the Android versionName.
version = "0.3.0"

kotlin {
    jvmToolchain(25)
    // Built with JDK 25 but runs on any Java 17 or newer, however it's started.
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
        freeCompilerArgs.add("-Xjdk-release=17")   // compile error if desktop uses an API newer than Java 17
    }
}

java {
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(project(":core"))
    implementation("com.formdev:flatlaf:3.7.2")   // the modern Swing look, in its dark theme
}

application {
    mainClass = "wifiwalkie.desktop.MainKt"
    applicationName = "wifi-walkie"
}

tasks.named<JavaExec>("run") {
    // Pass typed input through to the program's prompts.
    standardInput = System.`in`
}

// ---- Windows app: Wi-Fi Walkie.exe, which opens without a terminal and carries its own Java ----

val windowsAppDir = layout.buildDirectory.dir("windows-app")

/** Builds build/windows-app/Wi-Fi Walkie/ with jpackage (part of the JDK). Windows only. */
val windowsApp by tasks.registering(Exec::class) {
    group = "distribution"
    description = "Builds the Windows app folder: Wi-Fi Walkie.exe, no terminal, with its own Java runtime."
    dependsOn(tasks.named("installDist"))
    onlyIf { System.getProperty("os.name").startsWith("Windows") }
    val lib = layout.buildDirectory.dir("install/wifi-walkie/lib")
    val jdk = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(25) }
    inputs.dir(lib)
    outputs.dir(windowsAppDir)
    doFirst {
        delete(windowsAppDir)
        executable = jdk.get().metadata.installationPath.file("bin/jpackage.exe").asFile.path
    }
    args(
        "--type", "app-image",
        "--name", "Wi-Fi Walkie",
        "--app-version", version.toString(),
        "--input", lib.get().asFile.path,
        "--main-jar", "desktop-$version.jar",
        "--main-class", "wifiwalkie.desktop.MainKt",
        // Only what the app uses (found with jdeps), so the bundled Java stays small.
        "--add-modules", "java.base,java.desktop,java.prefs",
        "--jlink-options", "--strip-debug --no-header-files --no-man-pages",
        "--java-options", "-Dflatlaf.useNativeLibrary=false",
        "--dest", windowsAppDir.get().asFile.path,
    )
}

/** The Windows download: the app folder, zipped. */
val windowsZip by tasks.registering(Zip::class) {
    group = "distribution"
    description = "Zips the Windows app folder as wifi-walkie-<version>-windows.zip."
    dependsOn(windowsApp)
    from(windowsAppDir)
    archiveFileName = "wifi-walkie-$version-windows.zip"
    destinationDirectory = layout.buildDirectory.dir("distributions")
}
