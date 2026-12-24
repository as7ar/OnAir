package kr.astar.onair

import com.google.inject.Inject
import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.event.connection.PluginMessageEvent
import com.velocitypowered.api.event.player.ServerConnectedEvent
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent
import com.velocitypowered.api.plugin.Plugin
import com.velocitypowered.api.plugin.annotation.DataDirectory
import com.velocitypowered.api.proxy.ProxyServer
import com.velocitypowered.api.proxy.ServerConnection
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier
import kr.astar.onair.velocity.StreamProtocol
import kr.astar.onair.velocity.StreamProtocol.Message
import kr.astar.onair.velocity.StreamProtocol.Type
import org.slf4j.Logger
import templates.BuildConstants
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@Plugin(
    id = "onair",
    name = "OnAir-Velo",
    version = BuildConstants.VERSION,
    url = "https://grassproject.github.io",
    authors = ["AS7AR"]
)
class OnAir @Inject constructor(
    private val server: ProxyServer,
    private val logger: Logger,
    @DataDirectory private val directory: Path
) {
    private val identifier = MinecraftChannelIdentifier.from(StreamProtocol.CHANNEL)
    private enum class Platform {
        CHZZK, YOUTUBE, TOONATION, SOOP, TWITCH, WEFLAB, CIME;
        companion object {
            fun parse(value: String): Platform? = entries.firstOrNull { it.name.equals(value, true) }
        }
    }

    private data class Identity(val platform: Platform, val channelId: String, val displayName: String)

    private val identities = ConcurrentHashMap<Pair<UUID, Platform>, Identity>()
    private val owners = ConcurrentHashMap<Pair<Platform, String>, UUID>()
    private val properties = Properties()
    private lateinit var settingsFile: Path

    @Subscribe
    fun onProxyInitialization(event: ProxyInitializeEvent) {
        Files.createDirectories(directory)
        settingsFile = directory.resolve("streaming.properties")
        if (Files.exists(settingsFile)) Files.newInputStream(settingsFile).use(properties::load)
        else persist()
        loadConnections()
        server.channelRegistrar.register(identifier)
    }

    private fun connectionKey(owner: UUID, platform: Platform, field: String) =
        "connection.$owner.${platform.name}.$field"

    private fun persist() {
        synchronized(properties) {
            Files.newOutputStream(settingsFile).use { properties.store(it, "OnAir proxy connection registry") }
        }
    }

    private fun saveConnection(owner: UUID, identity: Identity) {
        synchronized(properties) {
            properties.setProperty(connectionKey(owner, identity.platform, "id"), identity.channelId)
            properties.setProperty(connectionKey(owner, identity.platform, "display"), identity.displayName)
            persist()
        }
    }

    private fun removeConnection(owner: UUID, platform: Platform) {
        synchronized(properties) {
            properties.remove(connectionKey(owner, platform, "id"))
            properties.remove(connectionKey(owner, platform, "display"))
            persist()
        }
    }

    private fun loadConnections() {
        properties.stringPropertyNames().filter { it.startsWith("connection.") && it.endsWith(".id") }.forEach { key ->
            val parts = key.removePrefix("connection.").removeSuffix(".id").split(".")
            if (parts.size != 2) return@forEach
            val owner = runCatching { UUID.fromString(parts[0]) }.getOrNull() ?: return@forEach
            val platform = Platform.parse(parts[1]) ?: return@forEach
            val channelId = properties.getProperty(key)?.takeIf(String::isNotBlank) ?: return@forEach
            val displayName = properties.getProperty(connectionKey(owner, platform, "display")).orEmpty()
            val identity = Identity(platform, channelId, displayName)
            identities[owner to platform] = identity
            owners[platform to channelId] = owner
        }
    }

    private fun send(target: ServerConnection, message: Message): Boolean =
        target.server.sendPluginMessage(identifier, StreamProtocol.encode(message))

    private fun restorePlayer(owner: UUID, target: ServerConnection? = null) {
        val connection = target
            ?: server.getPlayer(owner).orElse(null)?.currentServer?.orElse(null)
            ?: return

        identities.filterKeys { it.first == owner }.values.forEach { identity ->
            val sent = send(
                connection,
                Message(Type.RESTORE, owner.toString(), identity.platform.name, identity.channelId, identity.displayName)
            )
            if (!sent) {
                logger.warn("스트리밍 연결 정보 복원 패킷 전송 실패: player={}, platform={}, server={}",
                    owner, identity.platform, connection.server.serverInfo.name)
            }
        }
    }

    @Subscribe
    fun onPluginMessage(event: PluginMessageEvent) {
        if (event.identifier != identifier) return
        event.result = PluginMessageEvent.ForwardResult.handled()
        val source = event.source as? ServerConnection ?: return
        val packet = StreamProtocol.decode(event.data) ?: return
        val owner = packet.owner() ?: return
        if (source.player.uniqueId != owner) return

        when (packet.type) {
            Type.READY -> restorePlayer(owner, source)
            Type.CONNECT -> {
                val platform = packet.platform?.let(Platform::parse) ?: return
                val channelId = packet.channelId?.takeIf(String::isNotBlank) ?: return
                val identity = Identity(platform, channelId, packet.displayName.orEmpty())
                val previous = identities[owner to platform]
                val currentOwner = owners[platform to channelId]
                if (currentOwner != null && currentOwner != owner) {
                    send(source, Message(Type.FAILURE, owner.toString(), platform.name,
                        content = "이미 다른 플레이어가 등록한 채널입니다."))
                    return
                }
                try {
                    saveConnection(owner, identity)
                    identities[owner to platform] = identity
                    owners[platform to channelId] = owner
                    if (previous != null && previous.channelId != channelId) owners.remove(platform to previous.channelId, owner)
                    send(source, Message(Type.CONNECTED, owner.toString(), platform.name, channelId, identity.displayName))
                } catch (error: Throwable) {
                    logger.error("스트리밍 연결 정보 저장 실패", error)
                    send(source, Message(Type.FAILURE, owner.toString(), platform.name, content = "연결 정보를 저장하지 못했습니다."))
                }
            }
            Type.DISCONNECT -> {
                val platform = packet.platform?.let(Platform::parse) ?: return
                val identity = identities.remove(owner to platform)
                try {
                    removeConnection(owner, platform)
                    identity?.let { owners.remove(platform to it.channelId, owner) }
                    send(source, Message(Type.DISCONNECTED, owner.toString(), platform.name))
                } catch (error: Throwable) {
                    logger.error("스트리밍 연결 정보 삭제 실패", error)
                    identity?.let { identities[owner to platform] = it }
                }
            }
            else -> Unit
        }
    }

    @Subscribe
    fun onServerConnected(event: ServerConnectedEvent) {
        restorePlayer(event.player.uniqueId, event.server)
    }
}
