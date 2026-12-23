package kr.astar.onair.cmds

import kr.astar.onair.cmds.oa.OAHandler
import kr.astar.onair.data.UserData
import kr.astar.onair.player.Streamer
import kr.astar.onair.utils.ConfigSet
import kr.astar.onair.utils.Utils.sendMessage
import kr.astar.onair.utils.Utils.toPlatform
import kr.astar.onair.utils.Utils.translate
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player

class OACommand : Command(
    ConfigSet.Command.oa.name,
    ConfigSet.Command.oa.aliases,
    ConfigSet.Command.oa.description,
    "astar.oa.channel"
) {
    override fun execute(sender: CommandSender, args: Array<out String>): Boolean {
        if (sender !is Player) {
            sender.sendMessage("이 명령어는 플레이어만 사용할 수 있어.")
            return true
        }
        if (!sender.hasPermission("astar.oa.channel")) {
            sender.sendMessage(translate("command.oa.permission.no"), true)
            return true
        }

        val handler = OAHandler(sender)
        if (args.isEmpty()) {
            handler.help()
            return true
        }

        when (args[0]) {
            "등록" -> {
                if (args.size < 4) {
                    handler.help()
                    return true
                }
                Streamer(sender).connect(args[1].toPlatform(), args[2], args[3])
            }
            "등록해제" -> {
                if (args.size < 2) {
                    handler.help()
                    return true
                }
                Streamer(sender).disconnect(args[1].toPlatform())
            }
            "정보" -> handler.viewConnection(UserData(sender))
            "설정" -> {
                if (args.size < 3) {
                    handler.help()
                    return true
                }
                handler.setSetting(
                    args[1],
                    args[2],
                    args.getOrNull(3) ?: "none"
                )
            }
            "도움말" -> handler.help()
            else -> handler.help()
        }
        return true
    }

    override fun tabComplete(sender: CommandSender, args: Array<out String>): List<String> {
        val platforms = ConfigSet.plats
        val actions = listOf("등록", "등록해제", "정보", "설정", "도움말")
        val settings = listOf("채팅알림", "후원알림", "메세지대상", "채널이름")

        return when (args.size) {
            1 -> actions.filter { it.startsWith(args[0], true) }
            2 -> when (args[0]) {
                "등록", "등록해제" -> platforms.filter { it.startsWith(args[1], true) }
                "설정" -> settings.filter { it.startsWith(args[1], true) }
                else -> emptyList()
            }
            3 -> when {
                args[0] == "등록" -> listOf("채널명")
                args[0] == "설정" && args[1] == "채널이름" -> platforms
                args[0] == "설정" && args[1] in listOf("채팅알림", "후원알림") -> listOf("켜기", "끄기")
                args[0] == "설정" && args[1] == "메세지대상" -> listOf("스트리머만", "전체")
                else -> emptyList()
            }.filter { it.startsWith(args[2], true) }
            4 -> if (args[0] == "등록") listOf("ID")
                else if (args[1] == "채널이름") listOf("새채널이름")
                else emptyList()
            else -> emptyList()
        }
    }
}
