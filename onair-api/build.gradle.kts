import io.github.fassionfruit.gradle.NativeBuildSystem

plugins {
    kotlin("jvm")
    `java-library`
    alias(libs.plugins.fassionfruit)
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

fassionfruit {
    native {
        sourceDirectory.set(layout.projectDirectory.dir("native"))

        build {
            system.set(NativeBuildSystem.CARGO)
            profile.set("Release")
            arguments.set(emptyList())
            crossPlatform(
                io.github.fassionfruit.gradle.Platforms.LINUX_X86_64,
                io.github.fassionfruit.gradle.Platforms.WINDOWS_X86_64
            )
        }
    }
}

tasks.processResources {
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from("natives") {
        into("META-INF/fassionfruit/native")
    }
}

tasks.test {
    useJUnitPlatform()
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}
