package kr.astar.onair.runtime

import org.bukkit.configuration.file.YamlConfiguration
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

internal class YamlStore(private val file: File) {
    private val path = file.canonicalPath
    private val lock = locks.computeIfAbsent(path) { ReentrantReadWriteLock() }

    /** 채팅마다 메인 스레드에서 호출되므로, 파일이 바뀌지 않았으면 다시 파싱하지 않습니다. 반환값은 수정하지 마세요. */
    fun read(): YamlConfiguration = lock.read {
        if (!file.exists()) return@read YamlConfiguration()
        val modified = file.lastModified()
        val size = file.length()
        cache[path]?.takeIf { it.modified == modified && it.size == size }?.config
            ?: YamlConfiguration.loadConfiguration(file).also { cache[path] = Snapshot(modified, size, it) }
    }

    fun update(block: YamlConfiguration.() -> Unit) = lock.write {
        file.parentFile?.mkdirs()
        val config = if (file.exists()) YamlConfiguration.loadConfiguration(file) else YamlConfiguration()
        config.block()
        val temporary = File(file.parentFile, "${file.name}.tmp")
        config.save(temporary)
        try {
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        cache.remove(path)
        Unit
    }

    companion object {
        private val locks = ConcurrentHashMap<String, ReentrantReadWriteLock>()
        private val cache = ConcurrentHashMap<String, Snapshot>()
    }

    private class Snapshot(val modified: Long, val size: Long, val config: YamlConfiguration)
}

internal data class PlayerPreferences(
    val chatEnabled: Boolean = true,
    val donationEnabled: Boolean = true,
    val audience: NotificationAudience = NotificationAudience.OWNER,
    val hudPosition: String = "LEFT"
)

internal class PlayerRepository(
    private val folder: File,
    private val defaultChatEnabled: Boolean,
    private val defaultDonationEnabled: Boolean
) {
    private fun store(id: UUID) = YamlStore(File(folder, "${id}.yml"))

    fun preferences(id: UUID): PlayerPreferences {
        val config = store(id).read()
        return PlayerPreferences(
            config.getBoolean("preferences.chat", config.getBoolean("user.alert.chat", defaultChatEnabled)),
            config.getBoolean("preferences.donations", config.getBoolean("user.alert.donate", defaultDonationEnabled)),
            runCatching {
                val value = config.getString("preferences.audience") ?: config.getString("user.alert.target", "STREAMER")
                if (value.equals("EVERYONE", true)) NotificationAudience.SERVER else NotificationAudience.valueOf(value!!.uppercase())
            }.getOrDefault(NotificationAudience.OWNER),
            config.getString("preferences.hud-position", "LEFT")
                ?.uppercase()
                ?.takeIf { it in setOf("LEFT", "CENTER", "RIGHT") } ?: "LEFT"
        )
    }

    fun update(id: UUID, path: String, value: Any?) = store(id).update { set(path, value) }

    private fun legacyConnections(config: YamlConfiguration): List<StreamIdentity> =
        config.getStringList("user.connection-list").mapNotNull { name ->
            val platform = runCatching { StreamingPlatform.valueOf(name.uppercase()) }.getOrNull() ?: return@mapNotNull null
            val root = "user.connection.${platform.name.lowercase()}"
            val channelId = config.getString("$root.id") ?: return@mapNotNull null
            StreamIdentity(platform, channelId, config.getString("$root.display").orEmpty())
        }

    private fun parseStored(raw: String): StreamIdentity? {
        val parts = raw.split("|", limit = 3)
        if (parts.size != 3) return null
        val platform = runCatching { StreamingPlatform.valueOf(parts[0]) }.getOrNull() ?: return null
        return StreamIdentity(platform, parts[1], parts[2])
    }

    fun connections(id: UUID): List<StreamIdentity> {
        val config = store(id).read()
        val stored = config.getStringList("streams").mapNotNull(::parseStored)
        return (stored.ifEmpty { legacyConnections(config) }).distinctBy { it.platform }
    }

    fun putConnection(id: UUID, identity: StreamIdentity) = store(id).update {
        val existing = getStringList("streams").mapNotNull { raw ->
            val parts = raw.split("|", limit = 3)
            if (parts.size != 3) null else raw
        }.ifEmpty { legacyConnections(this).map { "${it.platform.name}|${it.channelId}|${it.displayName}" } }
        val streams = existing.filterNot { it.startsWith("${identity.platform.name}|") }.toMutableList()
        streams += "${identity.platform.name}|${identity.channelId}|${identity.displayName}"
        set("streams", streams)
        set("streamsByPlatform.${identity.platform.name}.id", identity.channelId)
        set("streamsByPlatform.${identity.platform.name}.display", identity.displayName)
    }

    fun removeConnection(id: UUID, platform: StreamingPlatform) = store(id).update {
        set("streams", getStringList("streams").filterNot { it.startsWith("${platform.name}|") })
        set("streamsByPlatform.${platform.name}", null)
        set("user.connection.${platform.name.lowercase()}", null)
        set("user.connection-list", getStringList("user.connection-list").filterNot { it.equals(platform.name, true) })
    }

    fun channel(id: UUID, platform: StreamingPlatform): StreamIdentity? {
        val config = store(id).read()
        val root = "streamsByPlatform.${platform.name}"
        val channelId = config.getString("$root.id") ?: config.getString("user.connection.${platform.name.lowercase()}.id") ?: return null
        return StreamIdentity(platform, channelId, config.getString("$root.display") ?: config.getString("user.connection.${platform.name.lowercase()}.display").orEmpty())
    }
}

internal class ChannelOwnershipRepository(file: File) {
    private val store = YamlStore(file)

    private fun key(platform: StreamingPlatform, channelId: String) =
        "${platform.name.lowercase()}:$channelId"

    @Synchronized
    fun owner(platform: StreamingPlatform, channelId: String): UUID? {
        val key = key(platform, channelId)
        val config = store.read()
        val stored = config.getString(key) ?: config.getString(channelId)?.also { legacy ->
            store.update {
                set(key, legacy)
                set(channelId, null)
            }
        }
        return stored?.let { runCatching { UUID.fromString(it) }.getOrNull() }
    }

    @Synchronized
    fun owner(channelId: String): UUID? {
        val config = store.read()
        val direct = config.getString(channelId)
            ?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        return direct ?: StreamingPlatform.entries.firstNotNullOfOrNull { platform ->
            config.getString(key(platform, channelId))
                ?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        }
    }

    @Synchronized
    fun claim(platform: StreamingPlatform, channelId: String, owner: UUID) {
        store.update { set(key(platform, channelId), owner.toString()) }
    }

    @Synchronized
    fun release(platform: StreamingPlatform, channelId: String, owner: UUID) {
        if (this.owner(platform, channelId) == owner) {
            store.update { set(key(platform, channelId), null) }
        }
    }
}
