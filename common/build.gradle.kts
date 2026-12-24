plugins {
    kotlin("jvm")
}

group = "${rootProject.group}.common"
version = rootProject.version

dependencies {
    implementation(libs.gson)
    implementation(project(":onair-api"))
    implementation(libs.chzzk4k.chat)
}
