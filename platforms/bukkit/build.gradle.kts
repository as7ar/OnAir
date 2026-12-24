plugins {
    kotlin("jvm")
    id("com.gradleup.shadow")
}

group = rootProject.group
version = rootProject.version

dependencies {
    implementation(project(":onair-api"))
    implementation(project(":common"))
    compileOnly(libs.gson)

    compileOnly(libs.paper.api)
    compileOnly(libs.anvilgui)
    compileOnly(libs.bstats)
    compileOnly(libs.skript)
    compileOnly(libs.placeholderapi)
    implementation(libs.chzzk4k.chat)
    implementation(libs.adventure.minimessage)
    implementation(libs.adventure.legacy)
    implementation("com.github.Chubbyduck1.Canvas:canvas-paper:0.2.1")
}

tasks.processResources {
    val props = mapOf("version" to version)
    inputs.properties(props)
    filteringCharset = "UTF-8"
    filesMatching("plugin.yml") {
        expand(props)
    }
}

tasks.shadowJar {
    archiveFileName.set("OnAir-${version}.jar")
    mergeServiceFiles()
    relocate("me.chubbyduck.canvas", "kr.astar.onair.libs.canvas")
    dependencies {
        include(project(":onair-api"))
        include(project(":common"))
        include(dependency("io.github.fassionfruit:core:.*"))
        include(dependency("com.github.Chubbyduck1.Canvas:.*"))
        exclude(dependency("net.kyori:.*"))
        exclude(dependency("com.google.code.gson:.*"))
        exclude(dependency("org.jetbrains:annotations"))
        exclude(dependency("org.jspecify:jspecify"))
    }
}

tasks.build {
    dependsOn(tasks.shadowJar)
}
