pluginManagement {
    repositories {
        maven("https://maven.fabricmc.net/")
        gradlePluginPortal()
        mavenCentral()
    }
}

rootProject.name = "onair"

include(
    ":onair-api",
    ":common",
    ":platforms:bukkit",
    ":platforms:velocity",
    ":client",
    ":client-26.3",
    ":client-26.1"
)

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
        maven("https://repo.papermc.io/repository/maven-public/")
        maven("https://oss.sonatype.org/content/groups/public/")
        maven("https://jitpack.io")
        maven("https://repo.extendedclip.com/content/repositories/placeholderapi/")
        maven("https://repo.codemc.io/repository/maven-snapshots/")
        maven("https://repo.skriptlang.org/releases")
        maven("https://repo.gradle.org/gradle/repo")
        maven("https://hub.spigotmc.org/nexus/content/repositories/snapshots/")
    }
}
