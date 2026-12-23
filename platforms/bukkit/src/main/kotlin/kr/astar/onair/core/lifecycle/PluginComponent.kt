package kr.astar.onair.core.lifecycle

import kr.astar.onair.core.PluginContext

interface PluginComponent {
    val priority: Int
        get() = 0

    fun enable(context: PluginContext)

    fun disable(context: PluginContext)
}
