package kr.astar.onair.utils

import kr.astar.onair.OnAir
import org.bukkit.configuration.file.YamlConfiguration
import java.io.File

object ConfigSet {
    private val plugin get() = OnAir.plugin
    private val config get() = plugin.config
    private val commandFile get() = File(plugin.dataFolder, "command.yml")
    private val commandConfig: YamlConfiguration
        get() = YamlConfiguration.loadConfiguration(commandFile)

    val prefix: String
        get() = commandConfig.getString("prefix")
            ?: "<b><gradient:#E7B0B0:#BA4242>[ OnAir ]</gradient></b> "

    object Command {
        object oa {
            val name: String get() = ConfigSet.commandConfig.getString("command.oa.name") ?: "oa"
            val aliases: List<String> get() = ConfigSet.commandConfig.getStringList("command.oa.aliases")
            val description: String get() = ConfigSet.commandConfig.getString("command.oa.description") ?: "OnAir 메인 명령어"
        }

        object oadmin {
            val name: String get() = ConfigSet.commandConfig.getString("command.oadmin.name") ?: "oadmin"
            val aliases: List<String> get() = ConfigSet.commandConfig.getStringList("command.oadmin.aliases")
            val description: String get() = ConfigSet.commandConfig.getString("command.oadmin.description") ?: "OnAir 관리자 명령어"
        }
    }

    val chatFormat: String? get() = getStringCompat("채팅.형식", "chat.format")
    val emoticon: String get() = getStringCompat("채팅.이모티콘", "chat.emoticon") ?: "&7(이모티콘)&f"
    val anon: String get() = getStringCompat("채팅.익명", "chat.anon") ?: "(익명)"
    val plats: List<String> get() = config.getStringList("platforms")

    object donation {
        val donationFormat: String? get() = getStringCompat("후원.형식", "donation.format")
        val showTitle: Boolean get() = config.getBoolean("후원.타이틀표시", true)
        val titleFormat: String? get() = getStringCompat("후원.타이틀형식", "donation.title-format")

        fun command(amount: Int): String? =
            getStringCompat("후원이벤트.$amount", "donation-event.$amount")
    }

    val debug: Boolean get() = config.getBoolean("debug", false)
    val colored: Boolean get() = config.getBoolean("플렛폼.채색", false)
    val en: Boolean get() = config.getBoolean("플렛폼.영어", false)
    val balloon: Boolean get() = config.getBoolean("soop.donation-balloon", false)

    object twitch {
        val TOKEN: String get() = config.getString("twitch.token") ?: ""
        val CLIENT_ID: String get() = config.getString("twitch.client.id") ?: ""
        val CLIENT_SECRET: String get() = config.getString("twitch.client.secret") ?: ""
    }

    object chzzk {
        object requiredTag {
            val enabled: Boolean get() = config.getBoolean("치지직.필수-태그.활성화", false)
            val keyword: String get() = config.getString("치지직.필수-태그.키워드") ?: ""
        }

        object requiredTitle {
            val enabled: Boolean get() = config.getBoolean("치지직.필수-타이틀.활성화", false)
            val keyword: String get() = config.getString("치지직.필수-타이틀.키워드") ?: ""
        }
    }

    private fun getStringCompat(vararg keys: String): String? {
        for (key in keys) {
            config.getString(key)?.let { return it }
        }
        return null
    }
}
