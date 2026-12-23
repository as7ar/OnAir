package kr.astar.onair.runtime

import me.clip.placeholderapi.expansion.PlaceholderExpansion
import org.bukkit.Bukkit
import org.bukkit.OfflinePlayer
import org.bukkit.plugin.java.JavaPlugin
import org.bukkit.plugin.messaging.PluginMessageListener
import java.nio.charset.StandardCharsets
import java.util.UUID

internal class OnAirPlaceholder(
    private val plugin: JavaPlugin,
    private val runtime: OnAirRuntime,
    private val ownership: ChannelOwnershipRepository
) : PlaceholderExpansion(), AutoCloseable {
    override fun getIdentifier() = "onair"
    override fun getAuthor() = "AS7AR"
    override fun getVersion() = plugin.description.version
    override fun persist() = true

    override fun close() {
        unregister()
    }

    override fun onRequest(player: OfflinePlayer?, params: String): String? {
        if (params.startsWith("check_connection_", true)) {
            val channelId = params.substring("check_connection_".length)
            return ownership.owner(channelId)?.toString() ?: "false"
        }

        val playerId = player?.uniqueId ?: return null
        if (params.equals("connection", true)) {
            return runtime.connections(playerId).joinToString(",") { it.platform.name }
        }

        val match = Regex("(youtube|toonation|chzzk|twitch|soop|weflab|cime)_(id|display)", RegexOption.IGNORE_CASE)
            .matchEntire(params) ?: return null
        val platform = StreamingPlatform.parse(match.groupValues[1]) ?: return ""
        val identity = runtime.identity(playerId, platform) ?: return ""
        return if (match.groupValues[2].equals("id", true)) identity.channelId else identity.displayName
    }
}

internal class VelocityBridge(
    private val plugin: JavaPlugin,
    private val runtime: OnAirRuntime
) : PluginMessageListener {
    companion object { private const val CHANNEL = "onair:main" }

    fun register() {
        plugin.server.messenger.registerIncomingPluginChannel(plugin, CHANNEL, this)
        plugin.server.messenger.registerOutgoingPluginChannel(plugin, CHANNEL)
    }

    fun close() {
        runCatching { plugin.server.messenger.unregisterIncomingPluginChannel(plugin, CHANNEL, this) }
        runCatching { plugin.server.messenger.unregisterOutgoingPluginChannel(plugin, CHANNEL) }
    }

    override fun onPluginMessageReceived(channel: String, carrier: org.bukkit.entity.Player, message: ByteArray) {
        if (channel != CHANNEL) return
        val parts = String(message, StandardCharsets.UTF_8).split(";")
        if (parts.isEmpty()) return
        runCatching {
            when (parts[0]) {
                "connection" -> {
                    if (parts.size < 5) return
                    val playerId = UUID.fromString(parts[1])
                    val display = parts[2]
                    val platform = StreamingPlatform.valueOf(parts[3])
                    val id = parts[4]
                    Bukkit.getPlayer(playerId)?.let { player ->
                        runtime.connect(player, platform, id, display).whenComplete { _, error ->
                            if (error != null) plugin.logger.warning("Velocity 채널 연결에 실패했습니다: ${error.cause?.message ?: error.message}")
                        }
                    }
                }
                "disconnection" -> {
                    if (parts.size < 3) return
                    val playerId = UUID.fromString(parts[1])
                    val platform = StreamingPlatform.valueOf(parts[2])
                    runtime.disconnect(playerId, platform)
                }
            }
        }.onFailure { plugin.logger.warning("잘못된 Velocity 메시지를 무시했습니다: ${it.message}") }
    }
}
