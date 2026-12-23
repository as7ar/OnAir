package kr.astar.onair.connector.platforms

import xyz.r2turntrue.chzzk4j.chat.ChzzkChatBuilder
import xyz.r2turntrue.chzzk4j.exception.ChannelNotExistsException
import kr.astar.onair.OnAir
import kr.astar.onair.connector.AbstractConnector
import kr.astar.onair.connector.EventBinder
import kr.astar.onair.data.ConnectionManager
import kr.astar.onair.enums.Platforms
import kr.astar.onair.utils.Utils.sendMessage
import kr.astar.onair.utils.Utils.translate
import org.bukkit.entity.Player

class ChkConnector : AbstractConnector(Platforms.CHZZK) {
    override fun connect(player: Player, id: String) = safeRun(player) {
        try {
            withUserData(player) { user, config ->
                if (!ConnectionManager.connectionCheck(player, id)) return@withUserData

                val channel = OnAir.chzzkClient.fetchChannel(id)?.get()
                    ?: throw ChannelNotExistsException("Cant find channel")
                val first = config.getBoolean("user.connection.chzzk.first", true)

                OnAir.cht.remove(player.uniqueId)?.let { previous ->
                    previous.closeBlocking()
                    previous.closeAsync()
                }

                val chat = ChzzkChatBuilder(OnAir.chzzkClient, id).build().apply {
                    connectBlocking()
                }

                OnAir.cht[player.uniqueId] =
                    if (first) EventBinder.bindChzzkEvents(chat, player) else chat

                user.connect(platform, id, channel.channelName)
                player.sendMessage(translate("alert.connection.chzzk", mapOf(
                    "name" to channel.channelName,
                    "fol" to channel.followerCount.toString()
                )), true)
            }
        } catch (e: ChannelNotExistsException) {
            player.sendMessage(translate(
                "alert.not.exist.channel",
                mapOf("err" to (e.message ?: "unknown"))
            ), true)
        }
    }

    override fun disconnect(player: Player) = disconnect(player, platform)
}
