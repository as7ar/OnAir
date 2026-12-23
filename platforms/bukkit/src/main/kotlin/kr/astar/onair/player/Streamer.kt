package kr.astar.onair.player

import kr.astar.onair.data.ConnectionManager
import kr.astar.onair.data.UserData
import kr.astar.onair.data.toChannelData
import kr.astar.onair.enums.Platforms
import kr.astar.onair.utils.Temp
import org.bukkit.entity.Player

class Streamer(private val player: Player) {
    fun getUserdata(): UserData = UserData(player)

    fun getPlayer(): Player = player

    fun connect(platforms: Platforms, channelName: String, id: String) {
        ConnectionManager.Manager(player).connect(platforms, channelName, id)
    }

    fun disconnect(platforms: Platforms) {
        ConnectionManager.Manager(player).disconnect(platforms)
    }

    fun disconnectAll() {
        getUserdata().getConnections().toList().forEach(::disconnect)
    }

    fun saveTemp() {
        val userData = getUserdata()
        val serialized = userData.getConnections()
            .joinToString("|") { userData.getChannelData(it).toString() }
        Temp.addTemp(player.uniqueId.toString(), serialized)
    }

    fun loadTemp() {
        val serialized = Temp.getTemp(player.uniqueId.toString(), String::class) ?: return
        serialized.split('|')
            .filter(String::isNotBlank)
            .forEach { entry ->
                runCatching { entry.toChannelData() }
                    .onSuccess { data ->
                        if (data.platforms != Platforms.UNKNOWN) {
                            connect(data.platforms, data.display, data.id)
                        }
                    }
            }
    }
}
