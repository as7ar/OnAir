package kr.astar.onair.core.connection

import kr.astar.onair.runtime.StreamingPlatform
import org.bukkit.entity.Player
import java.time.Instant
import java.util.UUID

interface PlatformConnector {
    val platform: StreamingPlatform

    fun connect(player: Player, channelId: String): ConnectionHandle
}

interface ConnectionHandle : AutoCloseable {
    val connectedAt: Instant

    override fun close()
}

data class ConnectionSession(
    val playerId: UUID,
    val platform: StreamingPlatform,
    val channelId: String,
    val connectedAt: Instant,
    internal val handle: ConnectionHandle
)
