package kr.astar.onair.data

import kr.astar.onair.OnAir
import kr.astar.onair.connector.platforms.*
import kr.astar.onair.enums.Platforms
import kr.astar.onair.utils.ConfigSet
import kr.astar.onair.utils.Utils.sendMessage
import kr.astar.onair.utils.Utils.translate
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.Player
import java.io.File

object ConnectionManager {
    private val plugin get() = OnAir.plugin
    private val lock = Any()

    internal val infoFile: File
        get() = File(plugin.dataFolder, "connection")

    internal val infoConfig: YamlConfiguration
        get() = synchronized(lock) {
            YamlConfiguration.loadConfiguration(infoFile)
        }

    fun setConfigValue(path: String, value: Any?) {
        setConfigValues(mapOf(path to value))
    }

    internal fun setConfigValues(values: Map<String, Any?>) {
        synchronized(lock) {
            val config = YamlConfiguration.loadConfiguration(infoFile)
            values.forEach { (path, value) -> config.set(path, value) }
            infoFile.parentFile?.mkdirs()
            config.save(infoFile)
        }
    }

    fun connectionCheck(player: Player, id: String): Boolean {
        val owner = infoConfig.getString(id) ?: return true
        if (owner == player.uniqueId.toString()) {
            player.sendMessage(translate("alert.already.u"), true)
            return false
        }

        player.sendMessage(translate("alert.already.con"), true)
        return false
    }

    fun isConnected(player: Player, platforms: Platforms): Boolean =
        UserData(player).getConfig().getBoolean(
            "user.connection.${platforms.name.lowercase()}.isConnected",
            false
        )

    class Manager(private val player: Player) {
        fun connect(platforms: Platforms, channelName: String, id: String) {
            if (!player.isOnline || !connectionCheck(player, id)) return

            when (platforms) {
                Platforms.CHZZK -> {
                    val liveStatus = OnAir.chzzkClient.fetchLiveStatus(id).get()
                    val tags = liveStatus.tags
                    val title = liveStatus.title

                    if (ConfigSet.chzzk.requiredTag.enabled &&
                        ConfigSet.chzzk.requiredTag.keyword !in tags
                    ) {
                        player.sendMessage(translate(
                            "alert.required.keyword.not.use.tags",
                            mapOf("current" to tags.joinToString(", "))
                        ), true)
                        return
                    }

                    if (ConfigSet.chzzk.requiredTitle.enabled &&
                        !title.contains(ConfigSet.chzzk.requiredTitle.keyword)
                    ) {
                        player.sendMessage(translate(
                            "alert.required.keyword.not.use.title",
                            mapOf("current" to title)
                        ), true)
                        return
                    }

                    ChkConnector().connect(player, id)
                }
                Platforms.YOUTUBE -> YtConnector().connect(player, id)
                Platforms.TOONATION -> TnConnector(channelName).connect(player, id)
                Platforms.SOOP -> SpConnector().connect(player, id)
                Platforms.TWITCH -> TwConnector().connect(player, id)
                Platforms.WEFLAB -> WfConnector().connect(player, id)
                else -> return
            }
        }

        fun disconnect(platforms: Platforms) {
            when (platforms) {
                Platforms.CHZZK -> ChkConnector().disconnect(player)
                Platforms.YOUTUBE -> YtConnector().disconnect(player)
                Platforms.TOONATION -> TnConnector("").disconnect(player)
                Platforms.SOOP -> SpConnector().disconnect(player)
                Platforms.TWITCH -> TwConnector().disconnect(player)
                Platforms.WEFLAB -> WfConnector().disconnect(player)
                else -> return
            }
        }
    }
}
