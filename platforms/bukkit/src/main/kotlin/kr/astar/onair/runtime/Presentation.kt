package kr.astar.onair.runtime

import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.minimessage.MiniMessage
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import net.kyori.adventure.translation.GlobalTranslator
import net.kyori.adventure.translation.TranslationStore
import net.kyori.adventure.util.UTF8ResourceBundleControl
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
    private val legacy = LegacyComponentSerializer.legacyAmpersand()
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
                supportedLocale to ResourceBundle.getBundle(
                    "locale.Bundle",
                    supportedLocale,
                    UTF8ResourceBundleControl.get()
                )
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
        val content = runCatching {
            if (message.contains('<')) mini.deserialize(message) else legacy.deserialize(message)
        }.getOrElse { Component.text(message) }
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

internal class RuntimeSettings(private val plugin: JavaPlugin) {
    val debug get() = plugin.config.getBoolean("debug", false)
    private val configuredPlatforms by lazy {
        plugin.config.getStringList("platforms").mapNotNull(StreamingPlatform::parse).toSet()
    }
    fun isPlatformEnabled(platform: StreamingPlatform): Boolean =
        configuredPlatforms.isEmpty() || platform in configuredPlatforms
    val chatFormat get() = plugin.config.getString("채팅.형식") ?: "&l[ &a{ch}&f ] &r{nick}: {msg} &7- &r[ {plat} ]"
    val donationFormat get() = plugin.config.getString("후원.형식") ?: "&l[ &a{ch}&f ] &e{paid}원 > &f{nick}: {msg}"
    val donationTitleFormat get() = plugin.config.getString("후원.타이틀형식") ?: "&e{paid}&f원 후원!"
    val donationTitleEnabled get() = plugin.config.getBoolean("후원.타이틀표시", true)
    val anonymousName get() = plugin.config.getString("채팅.익명") ?: "(익명)"
    val emoticon get() = plugin.config.getString("채팅.이모티콘") ?: "&7(이모티콘)&f"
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

    fun platformName(platform: StreamingPlatform): String {
        val name = if (englishPlatforms) platform.englishName else platform.koreanName
        if (!coloredPlatforms) return name
        val color = when (platform) {
            StreamingPlatform.CHZZK -> "&a"
            StreamingPlatform.YOUTUBE -> "&c"
            StreamingPlatform.TOONATION -> "&b"
            StreamingPlatform.SOOP -> "&9"
            StreamingPlatform.TWITCH -> "&d"
            StreamingPlatform.WEFLAB -> "&9"
        }
        return "$color$name&r"
    }

    fun donationCommand(amount: Double): String? =
        plugin.config.getString("후원이벤트.${amount.toInt()}")
}

internal fun formatLegacy(
    template: String,
    settings: RuntimeSettings,
    platform: StreamingPlatform,
    channel: String,
    nickname: String?,
    content: String?,
    amount: Double? = null
): String = template
    .replace("{ch}", channel.ifBlank { "UNKNOWN" })
    .replace("{plat}", settings.platformName(platform))
    .replace("{nick}", nickname ?: settings.anonymousName)
    .replace("{msg}", content.orEmpty())
    .replace("{paid}", amount?.toString()?.removeSuffix(".0").orEmpty())
    .replace(Regex("\\{[^}]*}|:[^:]+:"), settings.emoticon)
