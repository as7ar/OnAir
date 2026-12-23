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
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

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
        if (channel != CHANNEL || message.isEmpty() || message[0].toInt() != HELLO) return
        clients.add(player.uniqueId)
        sendSettings(player)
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
        private const val MAX_TEXT = 16_000
        private const val DEFAULT_BACKGROUND = 0x000000
    }
}
