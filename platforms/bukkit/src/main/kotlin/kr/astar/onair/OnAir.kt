package kr.astar.onair

import kr.astar.onair.runtime.OnAirRuntime
import org.bukkit.plugin.java.JavaPlugin

class OnAir : JavaPlugin() {
    companion object {
        lateinit var plugin: JavaPlugin
            private set
    }

    internal lateinit var runtime: OnAirRuntime

    override fun onLoad() {
        plugin = this
    }

    override fun onEnable() {
        kr.astar.api.core.NativeRuntime.start()
        runtime = OnAirRuntime(this)
        runtime.start()
    }

    override fun onDisable() {
        if (::runtime.isInitialized) runtime.stop()
        kr.astar.api.core.NativeRuntime.shutdown()
    }
}
