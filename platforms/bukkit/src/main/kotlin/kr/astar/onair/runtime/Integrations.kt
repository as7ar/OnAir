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
    private val pending = java.util.concurrent.ConcurrentHashMap<Pair<UUID, StreamingPlatform>, java.util.concurrent.CompletableFuture<StreamIdentity>>()
    private val channel = kr.astar.onair.velocity.StreamProtocol.CHANNEL

    fun register() {
        if (!runtime.proxyEnabled) return
        plugin.server.messenger.registerIncomingPluginChannel(plugin, channel, this)
        plugin.server.messenger.registerOutgoingPluginChannel(plugin, channel)
    }

    fun close() {
        pending.values.forEach { it.completeExceptionally(IllegalStateException("연결이 종료되었습니다.")) }
        pending.clear()
        if (!runtime.proxyEnabled) return
        runCatching { plugin.server.messenger.unregisterIncomingPluginChannel(plugin, channel, this) }
        runCatching { plugin.server.messenger.unregisterOutgoingPluginChannel(plugin, channel) }
    }

    private fun send(player: org.bukkit.entity.Player, message: kr.astar.onair.velocity.StreamProtocol.Message) {
        check(runtime.proxyEnabled && player.isOnline) { "Velocity에 연결할 수 없습니다." }
        player.sendPluginMessage(plugin, channel, kr.astar.onair.velocity.StreamProtocol.encode(message))
    }

    fun sync(player: org.bukkit.entity.Player, connections: List<StreamIdentity>) =
        send(player, kr.astar.onair.velocity.StreamProtocol.Message(
            kr.astar.onair.velocity.StreamProtocol.Type.SYNC,
            player.uniqueId.toString(),
            connections = connections.map {
                kr.astar.onair.velocity.StreamProtocol.Connection(
                    it.platform.name, it.channelId, it.displayName
                )
            }
        ))

    fun connect(player: org.bukkit.entity.Player, platform: StreamingPlatform, id: String, display: String,
                result: java.util.concurrent.CompletableFuture<StreamIdentity>) {
        val key = player.uniqueId to platform
        pending.put(key, result)?.completeExceptionally(IllegalStateException("연결 요청이 대체되었습니다."))
        try {
            send(player, kr.astar.onair.velocity.StreamProtocol.Message(
                kr.astar.onair.velocity.StreamProtocol.Type.CONNECT, player.uniqueId.toString(),
                platform.name, id, display
            ))
            java.util.concurrent.CompletableFuture.delayedExecutor(15, java.util.concurrent.TimeUnit.SECONDS).execute {
                if (pending.remove(key, result)) {
                    result.completeExceptionally(java.util.concurrent.TimeoutException(
                        "${platform.name} 연결 응답 시간이 초과되었습니다."
                    ))
                }
            }
        } catch (error: Throwable) {
            pending.remove(key, result)
            result.completeExceptionally(error)
        }
    }

    fun disconnect(playerId: UUID, platform: StreamingPlatform): Boolean {
        val player = Bukkit.getPlayer(playerId) ?: return false
        send(player, kr.astar.onair.velocity.StreamProtocol.Message(
            kr.astar.onair.velocity.StreamProtocol.Type.DISCONNECT, playerId.toString(), platform.name
        ))
        return true
    }

    override fun onPluginMessageReceived(channel: String, carrier: org.bukkit.entity.Player, message: ByteArray) {
        if (channel != this.channel || !runtime.proxyEnabled) return
        val packet = kr.astar.onair.velocity.StreamProtocol.decode(message) ?: return
        val owner = packet.owner() ?: return
        if (owner != carrier.uniqueId) return
        val platform = packet.platform?.let(StreamingPlatform::parse)
        val key = platform?.let { owner to it }
        when (packet.type) {
            kr.astar.onair.velocity.StreamProtocol.Type.SYNCED -> Unit
            kr.astar.onair.velocity.StreamProtocol.Type.CONNECTED -> {
                if (platform == null || key == null || packet.channelId == null) return
                val identity = StreamIdentity(platform, packet.channelId ?: return, packet.displayName.orEmpty())
                runCatching { runtime.proxyConnected(owner, identity) }.fold(
                    { pending.remove(key)?.complete(identity) },
                    { pending.remove(key)?.completeExceptionally(it) }
                )
            }
            kr.astar.onair.velocity.StreamProtocol.Type.DISCONNECTED -> {
                if (platform != null) runtime.proxyDisconnected(owner, platform)
            }
            kr.astar.onair.velocity.StreamProtocol.Type.FAILURE -> {
                if (key != null) {
                    val error = IllegalStateException(packet.content ?: "연결에 실패했습니다.")
                    val request = pending.remove(key)
                    if (request != null) request.completeExceptionally(error)
                    else runtime.proxySyncFailed(owner, platform)
                }
            }
            kr.astar.onair.velocity.StreamProtocol.Type.CHAT -> if (platform != null)
                runtime.chat(owner, platform, packet.nickname, packet.content)
            kr.astar.onair.velocity.StreamProtocol.Type.DONATION -> if (platform != null && packet.amount != null)
                runtime.donation(owner, platform, packet.nickname, packet.content, packet.amount ?: return)
            kr.astar.onair.velocity.StreamProtocol.Type.SUBSCRIPTION -> if (platform != null)
                runtime.subscription(owner, platform, packet.nickname, packet.month ?: 0, packet.tier ?: 0, packet.tierName, packet.content)
            else -> Unit
        }
    }
}
