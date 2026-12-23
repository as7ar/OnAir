package kr.astar.onair.core.connection

import kr.astar.onair.core.PluginContext
import kr.astar.onair.core.lifecycle.PluginComponent

class ConnectionComponent : PluginComponent {
    override fun enable(context: PluginContext) {
        val registry = ConnectorRegistry()
        context.register(registry)
        context.register(ConnectionService(registry))
    }

    override fun disable(context: PluginContext) {
        context.get<ConnectionService>().close()
        context.get<ConnectorRegistry>().clear()
    }
}
