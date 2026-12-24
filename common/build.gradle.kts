plugins {
    kotlin("jvm")
}

group = "${rootProject.group}.common"
version = rootProject.version

dependencies {
    implementation(libs.gson)
    implementation(project(":onair-api"))
    implementation(libs.chzzk4k.chat)

    testImplementation(platform("org.junit:junit-bom:5.10.1"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}
