package kr.astar.onair.core.config

import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.java.JavaPlugin
import java.io.File
import java.io.InputStreamReader

class ConfigurationRepository(
    private val plugin: JavaPlugin
) {
    private val cache = mutableMapOf<String, YamlConfiguration>()

    fun load(name: String, reload: Boolean = false): YamlConfiguration {
        if (!reload) cache[name]?.let { return it }

        val file = File(plugin.dataFolder, name)
        if (!file.exists()) {
            file.parentFile?.mkdirs()
            plugin.saveResource(name, false)
        }

        val configuration = YamlConfiguration.loadConfiguration(file)
        plugin.getResource(name)?.use { stream ->
            val defaults = YamlConfiguration.loadConfiguration(
                InputStreamReader(stream, Charsets.UTF_8)
            )
            configuration.setDefaults(defaults)
            configuration.options().copyDefaults(true)
            configuration.save(file)
        }

        cache[name] = configuration
        return configuration
    }

    fun invalidate(name: String? = null) {
        if (name == null) cache.clear() else cache.remove(name)
    }
}
