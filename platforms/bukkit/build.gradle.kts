plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.shadow)
}

group = rootProject.group
version = rootProject.version

dependencies {
    compileOnly(libs.spigot.api)
    compileOnly(libs.paper.api)

    implementation(project(":API"))
    implementation(project(":common"))

    compileOnly(libs.anvilgui)
    compileOnly(libs.bstats)
    compileOnly(libs.skript)
    implementation(libs.placeholderapi)
    implementation(libs.adventure.minimessage)
}

kotlin {
    jvmToolchain(21)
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
    minimize {
        exclude("kr.astar.*")
    }
    archiveFileName.set("OnAir-${version}.jar")
    archiveClassifier.set("all")
    mergeServiceFiles()
    dependencies {
        include(dependency("net.wesjd:anvilgui:1.10.6-SNAPSHOT"))
        include(project(":API"))
    }
}

tasks.build {
    dependsOn("shadowJar")
}
