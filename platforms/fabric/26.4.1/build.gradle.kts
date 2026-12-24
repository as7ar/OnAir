plugins {
    id("net.fabricmc.fabric-loom")
}

dependencies {
    minecraft("com.mojang:minecraft:26.4.1")
    implementation("net.fabricmc:fabric-loader:0.20.1")
    implementation("net.fabricmc.fabric-api:fabric-api:0.170.1+26.4.1")
    implementation("net.fabricmc:fabric-language-kotlin:1.14.4+kotlin.2.5.0")
}

kotlin {
    sourceSets.main {
        kotlin.srcDir("../common/src/main/kotlin")
    }
}

base {
    archivesName.set("OnAir-Fabric-26.4.1")
}
