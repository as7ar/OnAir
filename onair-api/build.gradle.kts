plugins {
    kotlin("jvm")
    `java-library`
}

group = rootProject.group
version = rootProject.version

dependencies {
    api(libs.fruit)
    api(libs.gson)

    testImplementation(platform("org.junit:junit-bom:5.10.1"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

val osName = System.getProperty("os.name").lowercase()
val archName = System.getProperty("os.arch").lowercase()
val hostOs = when {
    osName.startsWith("windows") -> "windows"
    osName.startsWith("mac") -> "macos"
    osName.startsWith("linux") -> "linux"
    else -> error("Unsupported build OS: $osName")
}
val hostArch = when (archName) {
    "amd64", "x86_64" -> "x86_64"
    "aarch64", "arm64" -> "aarch64"
    else -> error("Unsupported build architecture: $archName")
}
val rustTargets = mapOf(
    "linux-x86_64" to "x86_64-unknown-linux-gnu",
    "linux-aarch64" to "aarch64-unknown-linux-gnu",
    "windows-x86_64" to "x86_64-pc-windows-msvc",
    "macos-x86_64" to "x86_64-apple-darwin",
    "macos-aarch64" to "aarch64-apple-darwin",
)
val nativePlatform = "$hostOs-$hostArch"
val rustTarget = rustTargets[nativePlatform] ?: error("Unsupported build platform: $nativePlatform")
val nativeFile = when (hostOs) {
    "windows" -> "onair_native.dll"
    "macos" -> "libonair_native.dylib"
    else -> "libonair_native.so"
}

val cargoBuild = tasks.register<Exec>("cargoBuild") {
    workingDir = file("native")
    commandLine("cargo", "build", "--release", "--locked", "--target", rustTarget)
}

tasks.processResources {
    dependsOn(cargoBuild)
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from("native/target/$rustTarget/release/$nativeFile") {
        into("META-INF/fassionfruit/native/$nativePlatform")
    }
    from("natives") {
        into("META-INF/fassionfruit/native")
    }
}

tasks.test {
    useJUnitPlatform()
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}
