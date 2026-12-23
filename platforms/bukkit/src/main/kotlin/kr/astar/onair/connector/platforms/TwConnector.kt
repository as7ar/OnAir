package kr.astar.onair.connector.platforms

import kr.astar.onair.OnAir
import kr.astar.onair.connector.AbstractConnector
import kr.astar.onair.data.ConnectionManager
import kr.astar.onair.enums.Platforms
import kr.astar.onair.listeners.platforms.TwitchListener
import kr.astar.onair.utils.ConfigSet
import kr.astar.onair.utils.Utils.sendMessage
import kr.astar.onair.utils.Utils.translate
import kr.astar.api.twitchLiv.TwitchBuilder
import org.bukkit.entity.Player

class TwConnector : AbstractConnector(Platforms.TWITCH) {
    override fun connect(player: Player, id: String) = safeRun(player) {
        withUserData(player) { user, config ->
            if (!ConnectionManager.connectionCheck(player, id)) return@withUserData

            val first = config.getBoolean("user.connection.twitch.first", true)

            OnAir.tw[player.uniqueId]?.shutdown()

            val builder = TwitchBuilder().apply {
                this.id = id
                TOKEN = ConfigSet.twitch.TOKEN
                clientId = ConfigSet.twitch.CLIENT_ID
                clientSecret = ConfigSet.twitch.CLIENT_SECRET
                if (first) addListener(TwitchListener())
            }

            val twitch = builder.build()
            OnAir.tw[player.uniqueId] = twitch

            val name = twitch.fetchChannelName()
            val followers = twitch.fetchChannelFollowers()

            user.connect(platform, id, name)
            player.sendMessage(translate("alert.connection.twitch", mapOf(
                "name" to name,
                "fol" to followers.toString()
            )), true)
        }
    }

    override fun disconnect(player: Player) = disconnect(player, platform)
}
