package kr.astar.onair.core.connection

import kr.astar.onair.enums.Platforms
import org.bukkit.entity.Player
import java.time.Instant

interface PlatformConnector {
    val platform: Platforms

    fun connect(player: Player, channelId: String): ConnectionHandle
}

interface ConnectionHandle : AutoCloseable {
    val connectedAt: Instant

    override fun close()
}

data class ConnectionSession(
    val playerId: java.util.UUID,
    val platform: Platforms,
    val channelId: String,
    val connectedAt: Instant,
    internal val handle: ConnectionHandle
)
