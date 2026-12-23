package kr.astar.onair.core.storage

import org.bukkit.configuration.file.YamlConfiguration
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

class YamlDocument(
    private val file: File
) {
    private val lock = ReentrantReadWriteLock()

    fun read(): YamlConfiguration = lock.read {
        if (!file.exists()) return@read YamlConfiguration()
        YamlConfiguration.loadConfiguration(file)
    }

    fun update(action: YamlConfiguration.() -> Unit) = lock.write {
        val configuration = if (file.exists()) {
            YamlConfiguration.loadConfiguration(file)
        } else {
            YamlConfiguration()
        }

        configuration.action()
        val parent = file.toPath().toAbsolutePath().parent
        Files.createDirectories(parent)
        val temporary = Files.createTempFile(parent, "${file.name}.", ".tmp")

        try {
            configuration.save(temporary.toFile())
            runCatching {
                Files.move(
                    temporary,
                    file.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
                )
            }.getOrElse {
                Files.move(
                    temporary,
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            }
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    fun reload(): YamlConfiguration = read()
}
