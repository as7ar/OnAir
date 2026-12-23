plugins {
    kotlin("jvm")
    `java-library`
}

group = rootProject.group
version = rootProject.version

dependencies {
    api(libs.twitch4j)
    api(libs.chzzk4j)
    api(libs.cime4j)
    api(libs.slf4j)
    api(libs.jsoup)
    api(libs.selenium)
    api(libs.webdrivermanager)
    api(libs.gson)
    api(libs.google.api.client)
    api(libs.google.oauth.client)
    api(libs.youtube.api)
    api(libs.google.http.jackson)
    api(libs.okhttp)
}
