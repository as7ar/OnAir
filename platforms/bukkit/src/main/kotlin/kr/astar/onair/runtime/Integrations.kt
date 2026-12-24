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
            return runtime.owner(channelId)?.toString() ?: "false"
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
    private val channel = kr.astar.onair.velocity.StreamProtocol.CHANNEL

    fun register() {
        if (!runtime.proxyEnabled) return
        plugin.server.messenger.registerIncomingPluginChannel(plugin, channel, this)
        plugin.server.messenger.registerOutgoingPluginChannel(plugin, channel)
    }

    fun close() {
        if (!runtime.proxyEnabled) return
        runCatching { plugin.server.messenger.unregisterIncomingPluginChannel(plugin, channel, this) }
        runCatching { plugin.server.messenger.unregisterOutgoingPluginChannel(plugin, channel) }
    }

    private fun send(player: org.bukkit.entity.Player, message: kr.astar.onair.velocity.StreamProtocol.Message) {
        check(runtime.proxyEnabled && player.isOnline) { "Velocity에 연결할 수 없습니다." }
        player.sendPluginMessage(plugin, channel, kr.astar.onair.velocity.StreamProtocol.encode(message))
    }

    fun ready(player: org.bukkit.entity.Player) =
        send(player, kr.astar.onair.velocity.StreamProtocol.Message(
            kr.astar.onair.velocity.StreamProtocol.Type.READY, player.uniqueId.toString()
        ))

    fun registerConnection(player: org.bukkit.entity.Player, identity: StreamIdentity) =
        send(player, kr.astar.onair.velocity.StreamProtocol.Message(
            kr.astar.onair.velocity.StreamProtocol.Type.CONNECT, player.uniqueId.toString(),
            identity.platform.name, identity.channelId, identity.displayName
        ))

    fun disconnect(player: org.bukkit.entity.Player, platform: StreamingPlatform) =
        send(player, kr.astar.onair.velocity.StreamProtocol.Message(
            kr.astar.onair.velocity.StreamProtocol.Type.DISCONNECT, player.uniqueId.toString(), platform.name
        ))

    override fun onPluginMessageReceived(channel: String, carrier: org.bukkit.entity.Player, message: ByteArray) {
        if (channel != this.channel || !runtime.proxyEnabled) return
        val packet = kr.astar.onair.velocity.StreamProtocol.decode(message) ?: return
        val owner = packet.owner() ?: return
        if (owner != carrier.uniqueId) return
        val platform = packet.platform?.let(StreamingPlatform::parse)
        when (packet.type) {
            kr.astar.onair.velocity.StreamProtocol.Type.RESTORE -> {
                if (platform == null || packet.channelId.isNullOrBlank()) return
                runtime.restoreProxyConnection(
                    carrier, StreamIdentity(platform, packet.channelId ?: return, packet.displayName.orEmpty())
                )
            }
            kr.astar.onair.velocity.StreamProtocol.Type.CONNECTED -> {
                if (platform == null || packet.channelId == null) return
                runtime.proxyConnected(owner, StreamIdentity(platform, packet.channelId ?: return, packet.displayName.orEmpty()))
            }
            kr.astar.onair.velocity.StreamProtocol.Type.DISCONNECTED -> {
                if (platform != null) runtime.proxyDisconnected(owner, platform)
            }
            kr.astar.onair.velocity.StreamProtocol.Type.FAILURE -> {
                if (platform != null) runtime.proxyRegistrationFailed(owner, platform)
            }
            else -> Unit
        }
    }
}
