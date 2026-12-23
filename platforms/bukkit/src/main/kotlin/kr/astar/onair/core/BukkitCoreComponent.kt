package kr.astar.onair.core

import kr.astar.onair.core.commands.CommandRegistry
import kr.astar.onair.core.config.ConfigurationRepository
import kr.astar.onair.core.events.EventBus
import kr.astar.onair.core.events.EventRegistry
import kr.astar.onair.core.lifecycle.PluginComponent
import kr.astar.onair.core.scheduler.TaskScheduler
import java.util.logging.Level

class BukkitCoreComponent : PluginComponent {
    override fun enable(context: PluginContext) {
        val plugin = context.plugin
        context.register(TaskScheduler(plugin))
        context.register(EventRegistry(plugin))
        context.register(EventBus { error ->
            plugin.logger.log(Level.SEVERE, "Stream event listener failed", error)
        })
        context.register(CommandRegistry(plugin))
        context.register(ConfigurationRepository(plugin))
    }

    override fun disable(context: PluginContext) {
        context.get<EventBus>().close()
        context.get<EventRegistry>().close()
        context.get<TaskScheduler>().close()
    }
}
