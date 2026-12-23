package kr.astar.onair.runtime

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.minimessage.MiniMessage
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import java.io.File
import java.util.concurrent.ConcurrentHashMap

internal class MessageCatalog(private val plugin: org.bukkit.plugin.java.JavaPlugin) {
    private val cache = ConcurrentHashMap<String, JsonObject>()
    private val mini = MiniMessage.miniMessage()
    private val legacy = LegacyComponentSerializer.legacyAmpersand()
    private val legacyCodePattern = Regex("(?i)&[0-9A-FK-OR]")
    private val legacyTags = mapOf(
        '0' to "<black>", '1' to "<dark_blue>", '2' to "<dark_green>", '3' to "<dark_aqua>",
        '4' to "<dark_red>", '5' to "<dark_purple>", '6' to "<gold>", '7' to "<gray>",
        '8' to "<dark_gray>", '9' to "<blue>", 'a' to "<green>", 'b' to "<aqua>",
        'c' to "<red>", 'd' to "<light_purple>", 'e' to "<yellow>", 'f' to "<white>",
        'k' to "<obfuscated>", 'l' to "<bold>", 'm' to "<strikethrough>",
        'n' to "<underlined>", 'o' to "<italic>", 'r' to "<reset>"
    )
    private fun deserialize(message: String): Component {
        if (!message.contains('<')) return legacy.deserialize(message)
        val mixed = legacyCodePattern.replace(message) { match ->
            legacyTags[match.value.last().lowercaseChar()] ?: match.value
        }
        return mini.deserialize(mixed)
    }
    private val prefix by lazy { org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(File(plugin.dataFolder, "command.yml")).getString("prefix") ?: "<b><gradient:#E7B0B0:#BA4242>[ OnAir ]</gradient></b> " }

    private fun findNode(root: JsonObject, key: String): com.google.gson.JsonElement? {
        root.get(key)?.let { return it }
        return key.split('.').fold(root as com.google.gson.JsonElement?) { node, part ->
            node?.takeIf { it.isJsonObject }?.asJsonObject?.get(part)
        }
    }

    private fun languageRoot(): JsonObject {
        val language = plugin.config.getString("language", "ko") ?: "ko"
        val selected = File(plugin.dataFolder, "lang/$language.json")
            .takeIf { it.isFile }
            ?: File(plugin.dataFolder, "lang/ko.json")
        return cache.computeIfAbsent(selected.absolutePath) {
            if (!selected.isFile) JsonObject() else runCatching {
                JsonParser.parseString(selected.readText(Charsets.UTF_8)).asJsonObject
            }.getOrDefault(JsonObject())
        }
    }

    fun component(key: String, values: Map<String, String> = emptyMap()): Component {
        val root = languageRoot()
        var message = findNode(root, key)?.takeIf { it.isJsonPrimitive }?.asString ?: key
        values.forEach { (name, value) -> message = message.replace("{$name}", value) }
        message = message.replace("{plugin}", plugin.name)
        return runCatching { deserialize(message) }.getOrElse { Component.text(message) }
    }

    fun send(sender: CommandSender, key: String, values: Map<String, String> = emptyMap()) {
        val prefixComponent = runCatching { mini.deserialize(this.prefix) }.getOrDefault(Component.empty())
        sender.sendMessage(prefixComponent.append(component(key, values)))
    }

    fun sendList(sender: CommandSender, key: String, values: Map<String, String> = emptyMap()) {
        val root = languageRoot()
        val node = findNode(root, key)
        val lines = node?.takeIf { it.isJsonArray }?.asJsonArray ?: run {
            send(sender, key, values)
            return
        }
        val decoration = runCatching { mini.deserialize(prefix) }.getOrDefault(Component.empty())
        lines.forEach { line ->
            var message = line.asString
            values.forEach { (name, value) -> message = message.replace("{$name}", value) }
            message = message.replace("{plugin}", plugin.name)
            sender.sendMessage(decoration.append(runCatching { deserialize(message) }.getOrElse { Component.text(message) }))
        }
    }

    fun sendRaw(sender: CommandSender, message: String, prefixed: Boolean = true) {
        val content = runCatching { deserialize(message) }.getOrElse { Component.text(message) }
        val decoration = if (prefixed) runCatching { mini.deserialize(prefix) }.getOrDefault(Component.empty()) else Component.empty()
        sender.sendMessage(decoration.append(content))
    }

    fun broadcast(message: Component) = Bukkit.broadcast(message)
    fun invalidate() = cache.clear()
}

internal class RuntimeSettings(private val plugin: org.bukkit.plugin.java.JavaPlugin) {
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
