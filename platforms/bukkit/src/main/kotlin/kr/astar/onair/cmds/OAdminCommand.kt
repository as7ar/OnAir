package kr.astar.onair.cmds

import kr.astar.onair.OnAir
import kr.astar.onair.cmds.oa.OAdminHandler
import kr.astar.onair.utils.ConfigSet
import kr.astar.onair.utils.Debugger
import kr.astar.onair.utils.Utils.sendMessage
import kr.astar.onair.utils.Utils.translate
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player

class OAdminCommand : Command(
    ConfigSet.Command.oadmin.name,
    ConfigSet.Command.oadmin.aliases,
    ConfigSet.Command.oadmin.description,
    "astar.oa.admin"
) {
    private val plugin = OnAir.plugin

    override fun execute(sender: CommandSender, args: Array<out String>): Boolean {
        if (sender !is Player) {
            sender.sendMessage("이 명령어는 플레이어만 사용할 수 있어.")
            return true
        }
        if (!sender.hasPermission("astar.oa.admin")) {
            sender.sendMessage(translate("command.oa.permission.no"), true)
            return true
        }

        plugin.reloadConfig()
        val handler = OAdminHandler(sender)
        if (args.isEmpty()) {
            handler.help()
            return true
        }

        when (args[0]) {
            "플러그인초기화" -> {
                runCatching { handler.reset() }
                    .onFailure { error ->
                        sender.sendMessage(translate(
                            "command.got.problems",
                            mapOf("err" to (error.message ?: "unknown"))
                        ), true)
                        plugin.logger.severe("Failed to reset OnAir: ${error.message}")
                        error.printStackTrace()
                    }
            }
            "후원테스트" -> {
                val amount = args.getOrNull(1)?.toIntOrNull() ?: run {
                    sender.sendMessage(translate("command.invalid.value"), true)
                    return true
                }
                val target = args.getOrNull(2)?.let { Bukkit.getPlayer(it) } ?: if (args.size >= 3) {
                    sender.sendMessage(translate("command.invalid.player"), true)
                    return true
                } else sender
                handler.donationTest(amount, target)
            }
            "후원" -> {
                val amount = args.getOrNull(1)?.toIntOrNull() ?: run {
                    sender.sendMessage(translate("command.invalid.value"), true)
                    return true
                }
                val command = args.drop(2).joinToString(" ")
                if (command.isBlank()) {
                    handler.help()
                    return true
                }
                Debugger.debug("setting '$amount' command to '$command'")
                handler.setDonateExecutor(amount, command)
            }
            else -> {
                if (args.size < 3) {
                    handler.help()
                    return true
                }

                val target = Bukkit.getPlayer(args[0]) ?: run {
                    sender.sendMessage(translate("command.oadmin.invalid.player"), true)
                    return true
                }
                handler.modifySetting(
                    target,
                    args[1],
                    args[2],
                    args.getOrNull(3) ?: "none"
                )
            }
        }
        return true
    }

    override fun tabComplete(sender: CommandSender, args: Array<out String>): List<String> {
        val settings = listOf("채팅알림", "후원알림", "메세지대상", "채널이름")
        val suggestions = when (args.size) {
            1 -> Bukkit.getOnlinePlayers().map { it.name } +
                listOf("후원", "후원테스트", "플러그인초기화")
            2 -> if (args[0] == "후원" || args[0] == "후원테스트") {
                (1000..10000 step 1000).map { it.toString() }
            } else settings
            3 -> when {
                args[0] == "후원" -> listOf("명령어")
                args[0] == "후원테스트" -> Bukkit.getOnlinePlayers().map { it.name }
                args[1] == "채널이름" -> listOf("치지직", "유튜브", "투네이션", "숲", "트위치")
                args[1] == "채팅알림" || args[1] == "후원알림" -> listOf("켜기", "끄기")
                args[1] == "메세지대상" -> listOf("스트리머만", "전체")
                else -> emptyList()
            }
            4 -> if (args[1] == "채널이름") listOf("새채널이름") else emptyList()
            else -> emptyList()
        }
        return suggestions.filter { it.startsWith(args.lastOrNull().orEmpty(), true) }
    }
}
