package kr.astar.onair.core.events

import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.plugin.java.JavaPlugin

class EventRegistry(
    private val plugin: JavaPlugin
) : AutoCloseable {
    private val listeners = linkedSetOf<Listener>()
    private var closed = false

    fun register(listener: Listener) {
        check(!closed) { "Event registry is closed" }
        plugin.server.pluginManager.registerEvents(listener, plugin)
        listeners += listener
    }

    override fun close() {
        if (closed) return
        closed = true
        listeners.forEach { HandlerList.unregisterAll(it) }
        listeners.clear()
    }
}
