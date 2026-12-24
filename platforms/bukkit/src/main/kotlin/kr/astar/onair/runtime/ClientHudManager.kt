package kr.astar.onair.runtime

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.plugin.java.JavaPlugin
import org.bukkit.plugin.messaging.PluginMessageListener
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import org.bukkit.configuration.file.YamlConfiguration

internal class ClientHudManager(
    private val plugin: JavaPlugin,
    private val players: PlayerRepository
) : PluginMessageListener, Listener {
    private val clients = ConcurrentHashMap.newKeySet<UUID>()
    private val legacy = LegacyComponentSerializer.legacySection()

    fun register() {
        plugin.server.messenger.registerIncomingPluginChannel(plugin, CHANNEL, this)
        plugin.server.messenger.registerOutgoingPluginChannel(plugin, CHANNEL)
        Bukkit.getPluginManager().registerEvents(this, plugin)
    }

    fun close() {
        clients.clear()
        runCatching { plugin.server.messenger.unregisterIncomingPluginChannel(plugin, CHANNEL, this) }
        runCatching { plugin.server.messenger.unregisterOutgoingPluginChannel(plugin, CHANNEL) }
    }

    override fun onPluginMessageReceived(channel: String, player: Player, message: ByteArray) {
        if (channel != CHANNEL || message.isEmpty()) return
        runCatching {
            DataInputStream(ByteArrayInputStream(message)).use { input ->
                when (input.readUnsignedByte()) {
                    HELLO -> {
                        clients.add(player.uniqueId)
                        sendSettings(player)
                    }
                    UI_ACTION -> handleUiAction(player, input)
                }
            }
        }.onFailure { plugin.logger.fine("클라이언트 설정 요청 처리 실패: ${it.message}") }
    }

    fun openUserSettings(player: Player): Boolean {
        if (player.uniqueId !in clients) return false
        sendUserSettings(player)
        return true
    }

    fun openAdminSettings(player: Player): Boolean {
        if (!player.hasPermission("astar.oa.admin") || player.uniqueId !in clients) return false
        sendAdminSettings(player)
        return true
    }

    private fun sendUserSettings(player: Player) {
        val preferences = players.preferences(player.uniqueId)
        val connections = players.connections(player.uniqueId)
        val data = packet(OPEN_USER) {
            writeBoolean(preferences.chatEnabled)
            writeBoolean(preferences.donationEnabled)
            writeBoolean(preferences.audience == NotificationAudience.SERVER)
            writeInt(when (preferences.hudPosition) {
                "CENTER" -> 1
                "RIGHT" -> 2
                else -> 0
            })
            writeInt(connections.size)
            connections.forEach {
                writeUTF(it.platform.koreanName)
                writeUTF(it.displayName.ifBlank { it.channelId }.take(256))
            }
        }
        runCatching { player.sendPluginMessage(plugin, CHANNEL, data) }
            .onFailure { plugin.logger.fine("클라이언트 설정 화면 전송 실패: ${it.message}") }
    }

    private fun sendAdminSettings(player: Player) {
        val data = packet(OPEN_ADMIN) {
            writeBoolean(plugin.config.getBoolean("후원.타이틀표시", true))
        }
        runCatching { player.sendPluginMessage(plugin, CHANNEL, data) }
            .onFailure { plugin.logger.fine("관리자 설정 화면 전송 실패: ${it.message}") }
    }

    private fun handleUiAction(player: Player, input: DataInputStream) {
        val action = input.readUnsignedByte()
        val value = input.readInt()
        when (action) {
            ACTION_CHAT, ACTION_DONATION, ACTION_AUDIENCE, ACTION_HUD_POSITION -> {
                if (!player.hasPermission("astar.oa.channel")) return
                when (action) {
                    ACTION_CHAT -> players.update(player.uniqueId, "preferences.chat", value == 1)
                    ACTION_DONATION -> players.update(player.uniqueId, "preferences.donations", value == 1)
                    ACTION_AUDIENCE -> players.update(
                        player.uniqueId,
                        "preferences.audience",
                        if (value == 1) NotificationAudience.SERVER.name else NotificationAudience.OWNER.name
                    )
                    ACTION_HUD_POSITION -> {
                        val position = when (value) {
                            1 -> "CENTER"
                            2 -> "RIGHT"
                            else -> "LEFT"
                        }
                        updatePosition(player, position)
                    }
                }
                sendUserSettings(player)
            }
            ACTION_ADMIN_TITLE -> {
                if (!player.hasPermission("astar.oa.admin")) return
                plugin.config.set("후원.타이틀표시", value == 1)
                plugin.saveConfig()
                sendAdminSettings(player)
            }
            ACTION_DONATION_TEST -> {
                if (!player.hasPermission("astar.oa.admin") || value !in setOf(1000, 5000, 10000)) return
                val commandConfig = YamlConfiguration.loadConfiguration(File(plugin.dataFolder, "command.yml"))
                val commandName = commandConfig.getString("command.oadmin.name", "oadmin") ?: "oadmin"
                Bukkit.dispatchCommand(player, "$commandName 후원테스트 $value")
            }
        }
    }

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        clients.remove(event.player.uniqueId)
    }

    fun sendChat(player: Player, audience: NotificationAudience, message: Component): Set<UUID> =
        sendToAudience(player, audience, CHAT) {
            writeUTF(legacy.serialize(message).take(MAX_TEXT))
        }

    fun sendDonation(player: Player, audience: NotificationAudience, message: Component, title: Component?): Set<UUID> =
        sendToAudience(player, audience, DONATION) {
            writeUTF(legacy.serialize(message).take(MAX_TEXT))
            writeUTF(title?.let(legacy::serialize)?.take(MAX_TEXT).orEmpty())
        }

    private fun sendToAudience(
        player: Player,
        audience: NotificationAudience,
        type: Int,
        write: DataOutputStream.() -> Unit
    ): Set<UUID> {
        if (!plugin.config.getBoolean("클라이언트 HUD.활성화", true)) return emptySet()
        val recipients = if (audience == NotificationAudience.SERVER) Bukkit.getOnlinePlayers() else listOf(player)
        val packet = packet(type, write)
        val delivered = mutableSetOf<UUID>()
        recipients.filter { it.uniqueId in clients }.forEach { recipient ->
            sendSettings(recipient)
            runCatching { recipient.sendPluginMessage(plugin, CHANNEL, packet) }
                .onSuccess { delivered.add(recipient.uniqueId) }
                .onFailure { plugin.logger.fine("클라이언트 HUD 전송 실패: ${it.message}") }
        }
        return delivered
    }

    private fun sendSettings(player: Player) {
        val config = plugin.config
        val backgroundColor = config.getString("클라이언트 HUD.배경색", "#000000")
            ?.removePrefix("#")
            ?.takeIf { it.matches(Regex("[0-9a-fA-F]{6}")) }
            ?.toIntOrNull(16) ?: DEFAULT_BACKGROUND
        val data = packet(SETTINGS) {
            writeBoolean(config.getBoolean("클라이언트 HUD.활성화", true))
            writeInt(config.getInt("클라이언트 HUD.최대-줄", 5).coerceIn(1, 20))
            writeInt(config.getInt("클라이언트 HUD.표시-시간", 8).coerceIn(1, 120))
            writeInt(config.getInt("클라이언트 HUD.배경-투명도", 55).coerceIn(0, 100))
            writeInt(backgroundColor)
            writeInt(
                when (players.preferences(player.uniqueId).hudPosition) {
                    "CENTER" -> 1
                    "RIGHT" -> 2
                    else -> 0
                }
            )
        }
        runCatching { player.sendPluginMessage(plugin, CHANNEL, data) }
            .onFailure { plugin.logger.fine("클라이언트 HUD 설정 전송 실패: ${it.message}") }
    }

    fun updatePosition(player: Player, position: String) {
        players.update(player.uniqueId, "preferences.hud-position", position)
        sendSettings(player)
    }

    private fun packet(type: Int, write: DataOutputStream.() -> Unit): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeByte(type)
            write(out)
        }
        return bytes.toByteArray()
    }

    companion object {
        private const val CHANNEL = "onair:hud"
        private const val HELLO = 1
        private const val SETTINGS = 2
        private const val DONATION = 3
        private const val CHAT = 4
        private const val OPEN_USER = 5
        private const val OPEN_ADMIN = 6
        private const val UI_ACTION = 7
        private const val ACTION_CHAT = 1
        private const val ACTION_DONATION = 2
        private const val ACTION_AUDIENCE = 3
        private const val ACTION_HUD_POSITION = 4
        private const val ACTION_ADMIN_TITLE = 5
        private const val ACTION_DONATION_TEST = 6
        private const val MAX_TEXT = 16_000
        private const val DEFAULT_BACKGROUND = 0x000000
    }
}
