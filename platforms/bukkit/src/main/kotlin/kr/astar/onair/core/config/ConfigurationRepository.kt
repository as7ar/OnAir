package kr.astar.onair.core.config

import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.java.JavaPlugin
import java.io.File
import java.io.InputStreamReader
import org.bukkit.configuration.InvalidConfigurationException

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

        val configuration = YamlConfiguration()
        try {
            configuration.load(file)
        } catch (exception: InvalidConfigurationException) {
            throw IllegalStateException("${file.path} 설정 파일의 YAML 형식이 올바르지 않습니다.", exception)
        }
        plugin.getResource(name)?.use { stream ->
            val defaults = YamlConfiguration()
            try {
                defaults.load(InputStreamReader(stream, Charsets.UTF_8))
            } catch (exception: InvalidConfigurationException) {
                throw IllegalStateException("$name 기본 설정 파일의 YAML 형식이 올바르지 않습니다.", exception)
            }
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
