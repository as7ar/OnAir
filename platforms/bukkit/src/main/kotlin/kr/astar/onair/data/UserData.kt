package kr.astar.onair.data

import kr.astar.onair.OnAir
import kr.astar.onair.enums.MessageTarget
import kr.astar.onair.enums.Platforms
import kr.astar.onair.events.PlayerStreamingConnectionEvent
import kr.astar.onair.events.PlayerStreamingDisconnectionEvent
import org.bukkit.Bukkit
import org.bukkit.OfflinePlayer
import org.bukkit.configuration.file.YamlConfiguration
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class UserData(private val player: OfflinePlayer) {
    private val plugin = OnAir.plugin
    private val file = File(plugin.dataFolder, "userdata/${player.uniqueId}.yml")
    private val lock = locks.computeIfAbsent(player.uniqueId) { Any() }

    fun getFile(): File = synchronized(lock) {
        if (!file.exists()) {
            file.parentFile?.mkdirs()
            file.createNewFile()
        }
        file
    }

    fun getConfig(): YamlConfiguration = synchronized(lock) {
        YamlConfiguration.loadConfiguration(getFile())
    }

    fun getChat(): Boolean = getConfig().getBoolean("user.alert.chat", true)

    fun setChat(bool: Boolean) = updateConfig("user.alert.chat", bool)

    fun getDonate(): Boolean = getConfig().getBoolean("user.alert.donate", true)

    fun setDonate(bool: Boolean) = updateConfig("user.alert.donate", bool)

    fun getMessageTarget(): MessageTarget =
        getConfig().getString("user.alert.target")
            ?.let { runCatching { MessageTarget.valueOf(it.uppercase()) }.getOrNull() }
            ?: MessageTarget.STREAMER

    fun setMessageTarget(target: MessageTarget) =
        updateConfig("user.alert.target", target.name)

    fun getChannelData(platforms: Platforms): ChannelData {
        val config = getConfig()
        val path = "user.connection.${platforms.name.lowercase()}"
        return ChannelData(
            platforms,
            config.getString("$path.display").orEmpty(),
            config.getString("$path.id").orEmpty()
        )
    }

    fun getConnections(): MutableList<Platforms> =
        getConfig().getStringList("user.connection-list")
            .mapNotNull { runCatching { Platforms.valueOf(it.uppercase()) }.getOrNull() }
            .distinct()
            .toMutableList()

    fun addConnection(platform: Platforms) {
        synchronized(lock) {
            val config = YamlConfiguration.loadConfiguration(getFile())
            val connections = config.getStringList("user.connection-list").toMutableSet()
            connections += platform.name
            config.set("user.connection-list", connections.toList())
            config.save(file)
        }
    }

    fun removeConnection(platform: Platforms) {
        synchronized(lock) {
            val config = YamlConfiguration.loadConfiguration(getFile())
            val connections = config.getStringList("user.connection-list").toMutableSet()
            connections -= platform.name
            config.set("user.connection-list", connections.toList())
            config.set("user.connection.${platform.name.lowercase()}", null)
            config.save(file)
        }
    }

    private fun updateConfig(path: String, value: Any?) {
        synchronized(lock) {
            val config = YamlConfiguration.loadConfiguration(getFile())
            config.set(path, value)
            config.save(file)
        }
    }

    fun connect(platform: Platforms, id: String, display: String? = null) {
        synchronized(lock) {
            val config = YamlConfiguration.loadConfiguration(getFile())
            val path = "user.connection.${platform.name.lowercase()}"
            config.set("$path.first", false)
            config.set("$path.isConnected", true)
            config.set("$path.id", id)
            if (display != null) config.set("$path.display", display)
            val connections = config.getStringList("user.connection-list").toMutableSet()
            connections += platform.name
            config.set("user.connection-list", connections.toList())
            config.save(file)
        }

        ConnectionManager.setConfigValues(mapOf(
            id to player.uniqueId.toString(),
            "${player.uniqueId}.${platform.name.lowercase()}" to id
        ))

        player.player?.let {
            Bukkit.getPluginManager().callEvent(
                PlayerStreamingConnectionEvent(it, platform, id, display ?: getChannelData(platform).display)
            )
        }
    }

    fun disconnect(platform: Platforms, id: String) {
        synchronized(lock) {
            val config = YamlConfiguration.loadConfiguration(getFile())
            val path = "user.connection.${platform.name.lowercase()}"
            config.set("$path.first", null)
            config.set("$path.isConnected", null)
            config.set("$path.id", null)
            config.set("$path.display", null)
            val connections = config.getStringList("user.connection-list").toMutableSet()
            connections -= platform.name
            config.set("user.connection-list", connections.toList())
            config.save(file)
        }

        ConnectionManager.setConfigValues(mapOf(
            "${player.uniqueId}.${platform.name.lowercase()}" to null,
            id to null
        ))

        player.player?.let {
            Bukkit.getPluginManager().callEvent(PlayerStreamingDisconnectionEvent(it, platform))
        }
    }

    companion object {
        private val locks = ConcurrentHashMap<UUID, Any>()
    }
}
