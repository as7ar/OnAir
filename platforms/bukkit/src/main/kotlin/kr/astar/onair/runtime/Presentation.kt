package kr.astar.onair.runtime

import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.JoinConfiguration
import net.kyori.adventure.text.minimessage.MiniMessage
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder
import net.kyori.adventure.translation.GlobalTranslator
import net.kyori.adventure.translation.TranslationStore
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.java.JavaPlugin
import java.io.File
import java.text.MessageFormat
import java.util.Locale
import java.util.ResourceBundle

internal class MessageCatalog(private val plugin: JavaPlugin) {
    private val mini = MiniMessage.miniMessage()
    private val prefix by lazy {
        YamlConfiguration.loadConfiguration(File(plugin.dataFolder, "command.yml"))
            .getString("prefix")
            ?: "<b><gradient:#E7B0B0:#BA4242>[ OnAir ]</gradient></b> "
    }

    private lateinit var store: TranslationStore.StringBased<MessageFormat>
    private lateinit var defaultBundle: ResourceBundle
    private lateinit var locale: Locale

    fun load() {
        close()

        val language = plugin.config.getString("lang", "ko_KR")
            ?.takeIf(String::isNotBlank)
            ?: "ko_KR"
        locale = Locale.forLanguageTag(language.replace('_', '-'))

        val availableLocales = plugin.getResource("locale/locales.list")
            ?.bufferedReader(Charsets.UTF_8)
            ?.useLines { lines ->
                lines.map(String::trim)
                    .filter { it.isNotEmpty() && !it.startsWith("#") }
                    .map { Locale.forLanguageTag(it.replace('_', '-')) }
                    .toList()
            }
            .orEmpty()

        val bundles = availableLocales.mapNotNull { supportedLocale ->
            val resourceName = "locale/Bundle_${supportedLocale}.properties"
            if (plugin.javaClass.classLoader.getResource(resourceName) == null) {
                plugin.logger.warning("언어 리소스를 찾을 수 없습니다: $resourceName")
                return@mapNotNull null
            }

            runCatching {
                supportedLocale to ResourceBundle.getBundle("locale.Bundle", supportedLocale)
            }.onFailure {
                plugin.logger.warning("언어 '${supportedLocale}'를 불러오지 못했습니다: ${it.message}")
            }.getOrNull()
        }.toMap()

        if (bundles.isEmpty()) {
            error("사용 가능한 OnAir 언어 리소스가 없습니다.")
        }

        if (locale !in bundles) {
            val fallbackLocale = Locale.KOREA.takeIf { it in bundles } ?: bundles.keys.first()
            plugin.logger.warning("기본 언어 '$language'를 찾을 수 없어 '$fallbackLocale'로 대체합니다.")
            locale = fallbackLocale
        }

        defaultBundle = bundles.getValue(locale)

        store = TranslationStore.messageFormat(Key.key("astar:onair"))
        store.defaultLocale(locale)
        bundles.forEach { (supportedLocale, translations) ->
            store.registerAll(supportedLocale, translations, false)
        }
        check(GlobalTranslator.translator().addSource(store)) {
            "OnAir 번역 리소스를 등록하지 못했습니다."
        }
    }

    fun text(key: String, vararg arguments: Any): String {
        if (!::defaultBundle.isInitialized) return key
        val pattern = runCatching { defaultBundle.getString(key) }.getOrElse { return key }
        return MessageFormat(pattern, locale).format(arguments)
    }

    fun component(key: String, values: Map<String, String> = emptyMap()): Component {
        if (!::store.isInitialized || !store.contains(key)) return Component.text(key)

        val arguments = values.values.map(Component::text).toTypedArray()
        return Component.translatable(key, *arguments)
    }

    fun send(sender: CommandSender, key: String, values: Map<String, String> = emptyMap()) {
        val decoration = runCatching { mini.deserialize(prefix) }.getOrDefault(Component.empty())
        sender.sendMessage(decoration.append(component(key, values)))
    }

    fun sendList(sender: CommandSender, key: String, values: Map<String, String> = emptyMap()) {
        val count = runCatching { defaultBundle.getString("$key.count").toIntOrNull() }.getOrNull() ?: 0
        if (count <= 0) {
            send(sender, key, values)
            return
        }

        val decoration = runCatching { mini.deserialize(prefix) }.getOrDefault(Component.empty())
        repeat(count) { index ->
            val line = component("$key.$index", values)
            sender.sendMessage(decoration.append(line))
        }
    }

    fun sendRaw(sender: CommandSender, message: String, prefixed: Boolean = true) {
        val content = runCatching { mini.deserialize(message) }
            .getOrElse { Component.text(message) }
        val decoration = if (prefixed) {
            runCatching { mini.deserialize(prefix) }.getOrDefault(Component.empty())
        } else {
            Component.empty()
        }
        sender.sendMessage(decoration.append(content))
    }

    fun broadcast(message: Component) = Bukkit.broadcast(message)

    fun close() {
        if (::store.isInitialized) {
            GlobalTranslator.translator().removeSource(store)
        }
    }
}

internal class RuntimeSettings(private val plugin: JavaPlugin) : StreamingSettings {
    val debug get() = plugin.config.getBoolean("debug", false)
    private val configuredPlatforms by lazy {
        plugin.config.getStringList("platforms").mapNotNull(StreamingPlatform::parse).toSet()
    }
    fun isPlatformEnabled(platform: StreamingPlatform): Boolean =
        configuredPlatforms.isEmpty() || platform in configuredPlatforms
    val chatFormat get() = plugin.config.getString("채팅.형식")
        ?: "<bold>[</bold> <green>{ch}</green><white> ]</white> {nick}: {msg} <gray>-</gray> [ {plat} ]"
    val donationFormat get() = plugin.config.getString("후원.형식")
        ?: "<bold>[</bold> <green>{ch}</green><white> ]</white> <yellow>{paid}원</yellow> <gray>></gray> <white>{nick}</white> <light_purple>::</light_purple> <aqua>{msg}</aqua> <gray>-</gray> <bold><gold>[ 후원 ]</gold></bold>"
    val donationTitleFormat get() = plugin.config.getString("후원.타이틀형식")
        ?: "<yellow>{paid}</yellow><white>원 후원!</white>"
    val donationTitleEnabled get() = plugin.config.getBoolean("후원.타이틀표시", true)
    val anonymousName get() = plugin.config.getString("채팅.익명") ?: "(익명)"
    val emoticon get() = plugin.config.getString("채팅.이모티콘") ?: "<gray>(이모티콘)</gray><white>"
    val coloredPlatforms get() = plugin.config.getBoolean("플렛폼.채색", false)
    val englishPlatforms get() = plugin.config.getBoolean("플렛폼.영어", false)
    val soopBalloonAsWon get() = plugin.config.getBoolean("soop.donation-balloon", false)
    val chzzkTagRequired get() = plugin.config.getBoolean("치지직.필수-태그.활성화", false)
    val chzzkTagKeyword get() = plugin.config.getString("치지직.필수-태그.키워드").orEmpty()
    val chzzkTitleRequired get() = plugin.config.getBoolean("치지직.필수-타이틀.활성화", false)
    val chzzkTitleKeyword get() = plugin.config.getString("치지직.필수-타이틀.키워드").orEmpty()
    val youtubeKey get() = plugin.config.getString("youtube.key").orEmpty()
    val twitchToken get() = plugin.config.getString("twitch.token").orEmpty()
    val twitchClientId get() = plugin.config.getString("twitch.client.id").orEmpty()
    val twitchClientSecret get() = plugin.config.getString("twitch.client.secret").orEmpty()
    override val cimeAccessToken get() = plugin.config.getString("cime.api.accessToken").orEmpty()
    override val cimeRefreshToken get() = plugin.config.getString("cime.api.refreshToken").orEmpty()
    override val cimeClientId get() = plugin.config.getString("cime.client.id").orEmpty()
    override val cimeClientSecret get() = plugin.config.getString("cime.client.secret").orEmpty()

    override fun updateCimeTokens(accessToken: String, refreshToken: String) {
        val update = Runnable {
            plugin.config.set("cime.api.accessToken", accessToken)
            plugin.config.set("cime.api.refreshToken", refreshToken)
            plugin.saveConfig()
        }
        // 종료 중에는 작업을 예약할 수 없습니다. 갱신된 토큰을 잃지 않도록 바로 저장합니다.
        if (Bukkit.isPrimaryThread() || !plugin.isEnabled) update.run()
        else Bukkit.getScheduler().runTask(plugin, update)
    }

    fun platformName(platform: StreamingPlatform): String {
        val name = if (englishPlatforms) platform.englishName else platform.koreanName
        if (!coloredPlatforms) return name
        val color = when (platform) {
            StreamingPlatform.CHZZK -> "green"
            StreamingPlatform.YOUTUBE -> "red"
            StreamingPlatform.TOONATION -> "aqua"
            StreamingPlatform.SOOP -> "blue"
            StreamingPlatform.TWITCH -> "light_purple"
            StreamingPlatform.WEFLAB -> "blue"
            StreamingPlatform.CIME -> "#A855F7"
        }
        return "<$color>$name</$color>"
    }

    fun donationCommand(amount: Double): String? =
        plugin.config.getString("후원이벤트.${amount.toInt()}")
}

internal fun formatMessage(
    template: String,
    settings: RuntimeSettings,
    platform: StreamingPlatform,
    channel: String,
    nickname: String?,
    content: String?,
    amount: Double? = null,
    platformLabel: String? = null
): Component {
    val mini = MiniMessage.miniMessage()
    val formatted = template.replace(Regex("""\{(ch|plat|nick|msg|paid)\}""")) { match ->
        "<${match.groupValues[1]}>"
    }
    // 이모티콘 코드는 형식 문자열이 아니라 시청자 메시지에서 바꿉니다. 메시지의 태그는 해석하지 않습니다.
    val message = Component.join(
        JoinConfiguration.separator(mini.deserialize(settings.emoticon)),
        splitEmotes(platform, content.orEmpty()).map { Component.text(it) }
    )

    return mini.deserialize(
        formatted,
        Placeholder.unparsed("ch", channel.ifBlank { "UNKNOWN" }),
        Placeholder.component("plat", mini.deserialize(platformLabel ?: settings.platformName(platform))),
        Placeholder.unparsed("nick", nickname ?: settings.anonymousName),
        Placeholder.component("msg", message),
        Placeholder.unparsed("paid", amount?.let(::formatAmount).orEmpty())
    )
}
