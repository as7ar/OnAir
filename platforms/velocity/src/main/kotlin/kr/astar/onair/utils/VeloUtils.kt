package kr.astar.onair.utils

import kr.astar.onair.velocity.ConnectionData
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Properties
import java.util.UUID

object VeloUtils {
    private val properties = Properties()
    private lateinit var file: Path

    @Synchronized
    fun load(directory: Path) {
        Files.createDirectories(directory)
        file = directory.resolve("connections.properties")
        properties.clear()
        if (!Files.exists(file)) return
        Files.newBufferedReader(file).use(properties::load)
    }

    @Synchronized
    fun isKnown(playerId: UUID): Boolean = properties.containsKey("$playerId")

    @Synchronized
    fun connections(playerId: UUID): Map<String, ConnectionData> =
        properties.stringPropertyNames()
            .filter { it.startsWith("$playerId.") && it.endsWith(".id") }
            .associate { key ->
                val platform = key.removePrefix("$playerId.").removeSuffix(".id")
                val display = properties.getProperty("$playerId.$platform.display").orEmpty()
                platform to ConnectionData(display, properties.getProperty(key))
            }

    @Synchronized
    fun save(playerId: UUID, platform: String, data: ConnectionData): Boolean {
        val taken = properties.stringPropertyNames().any { key ->
            key.endsWith(".$platform.id") && !key.startsWith("$playerId.") && properties.getProperty(key) == data.id
        }
        if (taken) return false
        properties.setProperty("$playerId", "true")
        properties.setProperty("$playerId.$platform.id", data.id)
        properties.setProperty("$playerId.$platform.display", data.display)
        persist()
        return true
    }

    @Synchronized
    fun remove(playerId: UUID, platform: String) {
        properties.setProperty("$playerId", "true")
        properties.remove("$playerId.$platform.id")
        properties.remove("$playerId.$platform.display")
        persist()
    }

    private fun persist() {
        val temporary = file.resolveSibling("${file.fileName}.tmp")
        Files.newBufferedWriter(temporary).use { properties.store(it, "OnAir connections") }
        Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING)
    }
}
