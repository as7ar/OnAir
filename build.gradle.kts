plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.kapt)
    alias(libs.plugins.shadow)
    id("java")
    `java-library`
    id("eclipse")
    id("org.jetbrains.gradle.plugin.idea-ext") version "1.1.8"
}

group = "kr.astar"
version = "1.3.0-a1"

subprojects {
    apply(plugin = "java-library")
    apply(plugin = "com.gradleup.shadow")
    apply(plugin = "org.jetbrains.kotlin.jvm")
    apply(plugin = "org.jetbrains.kotlin.kapt")
    apply(plugin = "eclipse")
    apply(plugin = "org.jetbrains.gradle.plugin.idea-ext")

    dependencies {
        implementation(libs.twitch4j)
        implementation(libs.chzzk4j)
        implementation(libs.cime4j)
        implementation(libs.slf4j)
        implementation(libs.jsoup)
        implementation(libs.selenium)
        implementation(libs.webdrivermanager)
        implementation(libs.gson)
        implementation(libs.google.api.client)
        implementation(libs.google.oauth.client)
        implementation(libs.youtube.api)
        implementation(libs.google.http.jackson)
        implementation(libs.okhttp)
    }
}

val targetJavaVersion = 21
kotlin {
    jvmToolchain(targetJavaVersion)
}

tasks.build {
    dependsOn("shadowJar")
}
