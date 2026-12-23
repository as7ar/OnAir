package kr.astar.onair.utils

import org.bukkit.Bukkit

enum class ServerPlatform {
    PAPER,
    SPIGOT,
    OTHER;

    companion object {
        val current: ServerPlatform by lazy {
            val name = Bukkit.getName().lowercase()
            when {
                name.contains("paper") || name.contains("purpur") || name.contains("folia") -> PAPER
                name.contains("spigot") || name.contains("craftbukkit") -> SPIGOT
                else -> OTHER
            }
        }

        val isPaper: Boolean
            get() = current == PAPER
    }
}
