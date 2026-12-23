package kr.astar.onair.core.commands

import org.bukkit.command.CommandExecutor
import org.bukkit.command.PluginCommand
import org.bukkit.command.TabCompleter
import org.bukkit.plugin.java.JavaPlugin

class CommandRegistry(
    private val plugin: JavaPlugin
) {
    fun bind(
        name: String,
        executor: CommandExecutor,
        tabCompleter: TabCompleter? = null
    ): PluginCommand {
        val command = requireNotNull(plugin.getCommand(name)) {
            "Command '$name' is missing from plugin.yml"
        }

        command.setExecutor(executor)
        if (tabCompleter != null) command.tabCompleter = tabCompleter
        return command
    }
}
