package kr.astar.onair.listeners

import kr.astar.onair.OnAir
import kr.astar.onair.data.ConnectionManager
import kr.astar.onair.data.UserData
import kr.astar.onair.data.event.ChatContent
import kr.astar.onair.data.event.DonateContent
import kr.astar.onair.enums.MessageTarget
import kr.astar.onair.enums.Platforms
import kr.astar.onair.events.StreamingChatEvent
import kr.astar.onair.events.StreamingDonateEvent
import kr.astar.onair.utils.ConfigSet
import kr.astar.onair.utils.Debugger
import kr.astar.onair.utils.Utils.generate
import kr.astar.onair.utils.Utils.performCommandAsOP
import kr.astar.onair.utils.Utils.sendMessage
import kr.astar.onair.utils.Utils.translate
import kr.astar.onair.utils.toComponent
import kr.astar.onair.utils.toLegacyString
import org.bukkit.Bukkit
import org.bukkit.entity.Player

class EventManager(private val platforms: Platforms) {
    private val plugin = OnAir.plugin

    fun onChat(chat: ChatContent) {
        val player = chat.offlinePlayer.player ?: return
        runOnMainThread {
            safely(player) {
                val userData = UserData(player)
                if (userData.getChat() && ConnectionManager.isConnected(player, platforms)) {
                    val formatted = formatMessage(
                        ConfigSet.chatFormat, chat.nickname, chat.content, player
                    )

                    when (userData.getMessageTarget()) {
                        MessageTarget.STREAMER -> player.sendMessage(formatted)
                        MessageTarget.EVERYONE -> Bukkit.broadcastMessage(formatted.toLegacyString())
                    }
                }

                Bukkit.getPluginManager().callEvent(
                    StreamingChatEvent(player, platforms, chat.nickname, chat.content)
                )
            }
        }
    }

    fun onDonate(donate: DonateContent) {
        val player = donate.offlinePlayer.player ?: return
        runOnMainThread {
            safely(player) {
                val userData = UserData(player)
                if (userData.getDonate() && ConnectionManager.isConnected(player, platforms)) {
                    val formatted = formatMessage(
                        ConfigSet.donation.donationFormat,
                        donate.nickname,
                        donate.content,
                        player,
                        donate.payAmount
                    )
                    val title = formatMessage(
                        ConfigSet.donation.titleFormat,
                        donate.nickname,
                        donate.content,
                        player,
                        donate.payAmount
                    )

                    if (ConfigSet.donation.showTitle) {
                        player.sendTitle("", title.toLegacyString())
                    }

                    when (userData.getMessageTarget()) {
                        MessageTarget.STREAMER -> player.sendMessage(formatted)
                        MessageTarget.EVERYONE -> Bukkit.broadcastMessage(formatted.toLegacyString())
                    }

                    executeCommand(player, donate)
                }

                Bukkit.getPluginManager().callEvent(
                    StreamingDonateEvent(
                        player, platforms, donate.nickname, donate.content, donate.payAmount
                    )
                )
            }
        }
    }

    private fun formatMessage(
        baseFormat: String?,
        nickname: String?,
        message: String?,
        player: Player,
        paid: Double? = null
    ) = (baseFormat
        ?.replace("{msg}", message.orEmpty())
        ?.replace("{nick}", nickname ?: ConfigSet.anon)
        ?.replace("{plat}", platforms.generate())
        ?.replace("{ch}", getChannelName(player))
        ?.replace("{paid}", paid?.toString().orEmpty())
        ?.replace(Regex("\\{[^}]*}|:[^:]+:"), ConfigSet.emoticon)
        ?.trim() ?: "{nick}: {msg}").toComponent()

    private fun executeCommand(player: Player, donate: DonateContent) {
        val command = ConfigSet.donation.command(donate.payAmount.toInt()) ?: return
        val consoleCommand = command.startsWith("console:", ignoreCase = true)
        val parsed = command
            .replace("{player}", player.name)
            .replace("{nick}", donate.nickname ?: ConfigSet.anon)
            .replace("{paid}", donate.payAmount.toString())
            .replace("{msg}", donate.content.orEmpty())
            .let { if (consoleCommand) it.substringAfter(':').trimStart() else it }

        Debugger.debug("Executing donation command: $parsed, console command: $consoleCommand")
        if (consoleCommand) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), parsed)
        } else {
            player.performCommandAsOP(parsed)
        }
    }

    private fun getChannelName(player: Player): String =
        UserData(player).getChannelData(platforms).display.ifBlank { "UNKNOWN" }

    private inline fun runOnMainThread(crossinline action: () -> Unit) {
        if (Bukkit.isPrimaryThread()) {
            action()
        } else {
            Bukkit.getScheduler().runTask(plugin, Runnable { action() })
        }
    }

    private inline fun safely(player: Player, action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            player.sendMessage(translate("system.boom", mapOf("err" to (e.message ?: "unknown"))), true)
            plugin.logger.severe("Failed to process ${platforms} event for ${player.name}: ${e.message}")
            e.printStackTrace()
        }
    }
}
