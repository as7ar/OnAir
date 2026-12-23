package kr.astar.onair.utils

import com.google.gson.Gson
import com.google.gson.JsonObject
import kr.astar.onair.OnAir
import kr.astar.onair.data.ConnectionManager
import kr.astar.onair.enums.Platforms
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.minimessage.MiniMessage
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

object Utils {
    private val plugin get() = OnAir.plugin
    private val gson = Gson()
    private val translations = ConcurrentHashMap<String, JsonObject>()
    private val miniMessage = MiniMessage.miniMessage()
    private val prefix get() = miniMessage.deserialize(ConfigSet.prefix)

    fun OnAir.reset(disable: Boolean) {
        log.warning("Disabling OnAir Plugin...")
        server.onlinePlayers.toList().forEach { player ->
            Debugger.debug("Disconnecting platforms for player: ${player.name}")
            player.sendMessage(translate("system.disabled.player"), true)

            Platforms.entries
                .filter { it != Platforms.UNKNOWN && it != Platforms.CIME }
                .forEach { platform ->
                    runCatching { ConnectionManager.Manager(player).disconnect(platform) }
                        .onFailure { log.warning("Failed to disconnect ${platform.name} for ${player.name}: ${it.message}") }
                }
        }

        OnAir.cht.values.toList().forEach { runCatching { it.closeBlocking(); it.closeAsync() } }
        OnAir.tn.values.toList().forEach { runCatching { it.close() } }
        OnAir.yt.values.toList().forEach { runCatching { it.close() } }
        OnAir.tw.values.toList().forEach { runCatching { it.shutdown() } }
        OnAir.sp.values.toList().forEach { runCatching { it.kill() } }
        OnAir.wf.values.toList().forEach { runCatching { it.close() } }

        OnAir.cht.clear()
        OnAir.tn.clear()
        OnAir.yt.clear()
        OnAir.tw.clear()
        OnAir.sp.clear()
        OnAir.wf.clear()
    }

    fun Player.sendMessage(string: String, withPrefix: Boolean = true) {
        val message = try {
            string.toMiniMessage()
        } catch (_: Exception) {
            string.toComponent()
        }
        this.sendMessage(if (withPrefix) prefix.append(message) else message)
    }

    fun Player.sendMessage(component: Component, withPrefix: Boolean = true) {
        this.sendMessage(if (withPrefix) prefix.append(component) else component)
    }

    fun Player.performCommandAsOP(command: String) = runTask {
        val wasOp = isOp
        try {
            isOp = true
            performCommand(command)
        } finally {
            isOp = wasOp
        }
    }

    fun Player.strUUID(): String = uniqueId.toString()
    fun UUID.str(): String = toString()
    fun String.toUUID(): UUID = UUID.fromString(this)

    fun translate(key: String): String {
        val language = plugin.config.getString("language") ?: "ko"
        val file = File(plugin.dataFolder, "lang/$language.json")
        val json = translations.computeIfAbsent(file.absolutePath) {
            if (!file.isFile) return@computeIfAbsent JsonObject()
            runCatching { gson.fromJson(file.readText(Charsets.UTF_8), JsonObject::class.java) }
                .getOrNull() ?: JsonObject()
        }
        return json.get(key)?.takeIf { it.isJsonPrimitive }?.asString
            ?.replace("{plugin}", plugin.name) ?: key
    }

    fun translate(key: String, placeholders: Map<String, String>): String {
        var message = translate(key)
        placeholders.forEach { (placeholder, value) ->
            message = message.replace("{$placeholder}", value)
        }
        return message
    }

    fun Platforms.generate(): String {
        val (name, color) = when (this) {
            Platforms.CHZZK -> (if (ConfigSet.en) "Chzzk" else "치지직") to "§a"
            Platforms.YOUTUBE -> (if (ConfigSet.en) "Youtube" else "유튜브") to "§c"
            Platforms.TOONATION -> (if (ConfigSet.en) "Toonation" else "투네이션") to "§b"
            Platforms.TWITCH -> (if (ConfigSet.en) "Twitch" else "트위치") to "§d"
            Platforms.SOOP -> (if (ConfigSet.en) "Soop" else "숲") to "§9"
            Platforms.WEFLAB -> (if (ConfigSet.en) "Weflab" else "위플랩") to "§9"
            else -> return "알 수 없음"
        }
        return if (ConfigSet.colored) "$color$name§r" else name
    }

    fun String.toPlatform(): Platforms {
        val value = lowercase()
        return when {
            "chzzk" in value || "치지직" in this -> Platforms.CHZZK
            "youtube" in value || "유튜브" in this -> Platforms.YOUTUBE
            "toonation" in value || "투네이션" in this -> Platforms.TOONATION
            "twitch" in value || "트위치" in this -> Platforms.TWITCH
            "soop" in value || "숲" in this -> Platforms.SOOP
            "weflab" in value || "위플랩" in this -> Platforms.WEFLAB
            else -> Platforms.UNKNOWN
        }
    }

    fun bannerGenerator(artLines: List<String>, version: String, author: String): Array<String> {
        val innerWidth = maxOf(
            artLines.maxOfOrNull { it.length } ?: 0,
            "Version: $version     author: $author".length
        )
        fun boxed(line: String) = "| ${line.padEnd(innerWidth)} |"

        val border = "+" + "=".repeat(innerWidth + 2) + "+"
        val separator = "|" + "=".repeat(innerWidth + 2) + "|"
        return buildList {
            add(border)
            artLines.forEach { add(boxed(it)) }
            add(separator)
            add(boxed("Version: $version     author: $author"))
            add(border)
        }.toTypedArray()
    }

    infix fun asynchronously(runnable: Runnable) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, runnable)
    }

    infix fun runTask(runnable: Runnable) {
        Bukkit.getScheduler().runTask(plugin, runnable)
    }
}
