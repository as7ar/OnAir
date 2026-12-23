package kr.astar.onair.core.connection

import kr.astar.onair.runtime.StreamingPlatform
import org.bukkit.entity.Player
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class ConnectionService(
    private val connectors: ConnectorRegistry
) : AutoCloseable {
    private val lock = Any()
    private val sessions = ConcurrentHashMap<Pair<UUID, StreamingPlatform>, ConnectionSession>()
    private var closed = false

    fun connect(player: Player, platform: StreamingPlatform, channelId: String): ConnectionSession =
        synchronized(lock) {
            check(!closed) { "Connection service is closed" }
            require(player.isOnline) { "Player is not online: ${player.uniqueId}" }
            require(channelId.isNotBlank()) { "Channel ID must not be blank" }

            val key = player.uniqueId to platform
            check(!sessions.containsKey(key)) {
                "Player is already connected to $platform: ${player.uniqueId}"
            }

            val handle = connectors.get(platform).connect(player, channelId)
            ConnectionSession(
                playerId = player.uniqueId,
                platform = platform,
                channelId = channelId,
                connectedAt = handle.connectedAt,
                handle = handle
            ).also { sessions[key] = it }
        }

    fun disconnect(playerId: UUID, platform: StreamingPlatform): Boolean = synchronized(lock) {
        val session = sessions.remove(playerId to platform) ?: return@synchronized false
        session.handle.close()
        true
    }

    fun disconnectAll(playerId: UUID): Int = synchronized(lock) {
        val keys = sessions.keys.filter { it.first == playerId }
        var disconnected = 0
        keys.forEach { key ->
            val session = sessions.remove(key) ?: return@forEach
            runCatching { session.handle.close() }
                .onSuccess { disconnected++ }
        }
        disconnected
    }

    fun find(playerId: UUID, platform: StreamingPlatform): ConnectionSession? =
        sessions[playerId to platform]

    fun findAll(playerId: UUID): List<ConnectionSession> =
        sessions.values.filter { it.playerId == playerId }

    fun all(): List<ConnectionSession> = sessions.values.toList()

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true

            val active = sessions.values.toList()
            sessions.clear()
            active.forEach { session ->
                runCatching { session.handle.close() }
            }
        }
    }
}
