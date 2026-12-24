import org.jetbrains.gradle.ext.settings
import org.jetbrains.gradle.ext.taskTriggers

plugins {
    kotlin("jvm")
    kotlin("kapt")
    id("com.gradleup.shadow")
    id("eclipse")
    id("org.jetbrains.gradle.plugin.idea-ext")
}

group = rootProject.group
version = rootProject.version

dependencies {
    implementation(project(":onair-api"))
    implementation(project(":common"))
    implementation(libs.chzzk4k.chat)

    compileOnly("com.velocitypowered:velocity-api:3.5.0-SNAPSHOT")
    kapt("com.velocitypowered:velocity-api:3.5.0-SNAPSHOT")
    implementation("org.jetbrains.kotlin:kotlin-stdlib-jdk8")
}

val templateSource = file("src/main/templates")
val templateDest = layout.buildDirectory.dir("generated/sources/templates")
val generateTemplates = tasks.register<Copy>("generateTemplates") {
    val props = mapOf("version" to project.version)
    inputs.properties(props)
    from(templateSource)
    into(templateDest)
    filteringCharset = "UTF-8"
    expand(props)
}

sourceSets.main.configure { java.srcDir(generateTemplates.map { it.outputs }) }

rootProject.idea.project.settings.taskTriggers.afterSync(generateTemplates)
rootProject.eclipse.synchronizationTasks(generateTemplates)

tasks.build {
    dependsOn(tasks.shadowJar)
}

tasks.shadowJar {
    archiveFileName.set("OnAir-velocity-${version}.jar")
    mergeServiceFiles()
//    dependencies {
//        include(project(":common"))
//        include(dependency("io.github.mrjimin:.*"))
//        include(dependency("org.jetbrains.kotlin:.*"))
//        include(dependency("io.ktor:.*"))
//        include(dependency("kotlinx"))
//        exclude(dependency("net.kyori:.*"))
//        exclude(dependency("org.jetbrains:annotations"))
//        exclude(dependency("org.jspecify:jspecify"))
//    }
}
