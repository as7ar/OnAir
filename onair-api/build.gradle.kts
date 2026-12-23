plugins {
    kotlin("jvm")
    `java-library`
}

group = rootProject.group
version = rootProject.version

dependencies {
    api(libs.fruit)
    compileOnly(libs.gson)
}

val osName = System.getProperty("os.name").lowercase()
val archName = System.getProperty("os.arch").lowercase()
val nativeOs = when {
    osName.contains("win") -> "windows"
    osName.contains("mac") -> "macos"
    else -> "linux"
}
val nativeArch = if (archName == "aarch64" || archName == "arm64") "aarch64" else "x86_64"
val nativeFile = when (nativeOs) {
    "windows" -> "onair_native.dll"
    "macos" -> "libonair_native.dylib"
    else -> "libonair_native.so"
}

val cargoBuild = tasks.register<Exec>("cargoBuild") {
    workingDir = file("native")
    commandLine("cargo", "build", "--release")
}

tasks.processResources {
    dependsOn(cargoBuild)
    from("native/target/release/$nativeFile") {
        into("META-INF/fassionfruit/native/$nativeOs-$nativeArch")
    }
    from("natives") {
        into("META-INF/fassionfruit/native")
    }
}
