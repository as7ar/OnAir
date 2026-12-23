package kr.astar.onair.core.connection

import kr.astar.onair.runtime.StreamingPlatform
import java.util.concurrent.ConcurrentHashMap

class ConnectorRegistry {
    private val connectors = ConcurrentHashMap<StreamingPlatform, PlatformConnector>()

    fun register(connector: PlatformConnector) {
        check(connectors.putIfAbsent(connector.platform, connector) == null) {
            "Connector already registered: ${connector.platform}"
        }
    }

    fun unregister(platform: StreamingPlatform): PlatformConnector? = connectors.remove(platform)

    fun get(platform: StreamingPlatform): PlatformConnector =
        connectors[platform] ?: error("No connector registered for platform: $platform")

    fun find(platform: StreamingPlatform): PlatformConnector? = connectors[platform]

    fun all(): Collection<PlatformConnector> = connectors.values.toList()

    fun clear() = connectors.clear()
}
