package kr.astar.onair.runtime

import me.clip.placeholderapi.expansion.PlaceholderExpansion
import org.bukkit.OfflinePlayer
import org.bukkit.plugin.java.JavaPlugin
import org.bukkit.plugin.messaging.PluginMessageListener
import kr.astar.onair.velocity.VeloChannel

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
    fun register() {
        plugin.server.messenger.registerIncomingPluginChannel(plugin, VeloChannel.CHANNEL, this)
        plugin.server.messenger.registerOutgoingPluginChannel(plugin, VeloChannel.CHANNEL)
    }

    fun close() {
        runCatching { plugin.server.messenger.unregisterIncomingPluginChannel(plugin, VeloChannel.CHANNEL, this) }
        runCatching { plugin.server.messenger.unregisterOutgoingPluginChannel(plugin, VeloChannel.CHANNEL) }
    }

    fun send(player: org.bukkit.entity.Player, fields: List<String>) =
        player.sendPluginMessage(plugin, VeloChannel.CHANNEL, VeloChannel.encode(fields))

    override fun onPluginMessageReceived(channel: String, player: org.bukkit.entity.Player, message: ByteArray) {
        if (channel != VeloChannel.CHANNEL) return
        val fields = VeloChannel.decode(message) ?: return
        runCatching {
            when (fields[0]) {
                VeloChannel.SYNC -> {
                    val identities = fields.drop(2).chunked(3).mapNotNull { entry ->
                        if (entry.size != 3) return@mapNotNull null
                        val platform = StreamingPlatform.parse(entry[0]) ?: return@mapNotNull null
                        StreamIdentity(platform, entry[1], entry[2])
                    }
                    runtime.sync(player, fields[1].toBoolean(), identities)
                }
                VeloChannel.REJECT -> {
                    val platform = StreamingPlatform.parse(fields[1]) ?: return
                    runtime.reject(player, platform)
                }
            }
        }.onFailure { plugin.logger.warning("Velocity 메시지 처리에 실패했습니다: ${it.message}") }
    }
}
