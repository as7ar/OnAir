package kr.astar.onair.core.lifecycle

import kr.astar.onair.core.PluginContext
import org.bukkit.plugin.java.JavaPlugin

class ComponentManager(
    private val plugin: JavaPlugin,
    private val context: PluginContext
) {
    private val components = mutableListOf<PluginComponent>()
    private val enabled = mutableListOf<PluginComponent>()
    private var started = false

    fun register(component: PluginComponent) {
        check(!started) { "Components cannot be registered after startup" }
        components += component
    }

    fun enable() {
        check(!started) { "Components are already started" }
        started = true

        try {
            components.sortedBy(PluginComponent::priority).forEach { component ->
                enabled += component
                component.enable(context)
            }
        } catch (error: Throwable) {
            disable()
            throw IllegalStateException("Failed to enable Bukkit components", error)
        }
    }

    fun disable() {
        enabled.asReversed().forEach { component ->
            runCatching { component.disable(context) }
                .onFailure { plugin.logger.severe("Failed to disable ${component.javaClass.simpleName}: ${it.message}") }
        }
        enabled.clear()
        context.clear()
        started = false
    }
}
