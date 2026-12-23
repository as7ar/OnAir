package kr.astar.onair.core.connection

import kr.astar.onair.enums.Platforms
import java.util.concurrent.ConcurrentHashMap

class ConnectorRegistry {
    private val connectors = ConcurrentHashMap<Platforms, PlatformConnector>()

    fun register(connector: PlatformConnector) {
        check(connectors.putIfAbsent(connector.platform, connector) == null) {
            "Connector already registered: ${connector.platform}"
        }
    }

    fun unregister(platform: Platforms): PlatformConnector? = connectors.remove(platform)

    fun get(platform: Platforms): PlatformConnector =
        connectors[platform] ?: error("No connector registered for platform: $platform")

    fun find(platform: Platforms): PlatformConnector? = connectors[platform]

    fun all(): Collection<PlatformConnector> = connectors.values.toList()

    fun clear() = connectors.clear()
}
