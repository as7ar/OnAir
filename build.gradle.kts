import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

plugins {
    base
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.kapt) apply false
    alias(libs.plugins.shadow) apply false
    alias(libs.plugins.fassionfruit) apply false
    id("net.fabricmc.fabric-loom") version "1.20-SNAPSHOT" apply false
    id("eclipse")
    id("org.jetbrains.gradle.plugin.idea-ext") version "1.4.1"
}

group = "kr.astar"
version = "2.0.0"

subprojects {
    apply(plugin = "java-library")
    apply(plugin = "org.jetbrains.kotlin.jvm")

    extensions.configure<KotlinJvmProjectExtension> {
        jvmToolchain(25)
    }
}
