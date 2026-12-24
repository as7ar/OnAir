package kr.astar.onair

import com.google.inject.Inject
import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.event.connection.DisconnectEvent
import com.velocitypowered.api.event.connection.PluginMessageEvent
import com.velocitypowered.api.event.player.ServerConnectedEvent
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent
import com.velocitypowered.api.plugin.Plugin
import com.velocitypowered.api.plugin.annotation.DataDirectory
import com.velocitypowered.api.proxy.ProxyServer
import com.velocitypowered.api.proxy.ServerConnection
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier
import io.github.mrjimin.chzzk4k.Chzzk
import kr.astar.api.core.NativeRuntime
import kr.astar.onair.runtime.*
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
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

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
) : StreamEventSink {
    private val identifier = MinecraftChannelIdentifier.from(StreamProtocol.CHANNEL)
    private val executor = Executors.newSingleThreadExecutor()
    private val sessions = ConcurrentHashMap<Pair<UUID, StreamingPlatform>, ActiveSession>()
    private val identities = ConcurrentHashMap<Pair<UUID, StreamingPlatform>, StreamIdentity>()
    private val owners = ConcurrentHashMap<Pair<StreamingPlatform, String>, UUID>()
    private val properties = Properties()
    private lateinit var settingsFile: Path
    private lateinit var adapters: AdapterRegistry
    private lateinit var chzzk: Chzzk

    private fun value(key: String) = properties.getProperty(key, "")

    @Subscribe
    fun onProxyInitialization(event: ProxyInitializeEvent) {
        NativeRuntime.start()
        Files.createDirectories(directory)
        val file = directory.resolve("streaming.properties")
        settingsFile = file
        if (Files.exists(file)) Files.newInputStream(file).use { properties.load(it) }
        else Files.newOutputStream(file).use {
            properties.setProperty("debug", "false")
            properties.setProperty("youtube.key", "")
            properties.setProperty("twitch.token", "")
            properties.setProperty("soop.donation-balloon", "false")
            properties.setProperty("chzzk.required-tag", "")
            properties.setProperty("chzzk.required-title", "")
            properties.setProperty("chzzk.client.id", "")
            properties.setProperty("chzzk.client.secret", "")
            properties.setProperty("chzzk.api.accessToken", "")
            properties.setProperty("chzzk.api.refreshToken", "")
            properties.setProperty("chzzk.cookie.ses", "")
            properties.setProperty("chzzk.cookie.aut", "")
            properties.setProperty("cime.client.id", "")
            properties.setProperty("cime.client.secret", "")
            properties.setProperty("cime.api.accessToken", "")
            properties.setProperty("cime.api.refreshToken", "")
            properties.store(it, "OnAir streaming")
        }
        loadConnections()
        val debug = value("debug").toBoolean()
        chzzk = Chzzk {
            this.debug = debug
            val id = value("chzzk.client.id")
            val secret = value("chzzk.client.secret")
            val access = value("chzzk.api.accessToken")
            val refresh = value("chzzk.api.refreshToken")
            val ses = value("chzzk.cookie.ses")
            val aut = value("chzzk.cookie.aut")
            if (id.isNotBlank() && secret.isNotBlank()) apiKey(id, secret)
            if (access.isNotBlank()) oauth(access, refresh.takeIf(String::isNotBlank))
            if (aut.isNotBlank() && ses.isNotBlank()) cookies(aut, ses)
        }
        val settings = object : StreamingSettings {
            override val cimeAccessToken get() = value("cime.api.accessToken")
            override val cimeRefreshToken get() = value("cime.api.refreshToken")
            override val cimeClientId get() = value("cime.client.id")
            override val cimeClientSecret get() = value("cime.client.secret")
            override fun updateCimeTokens(accessToken: String, refreshToken: String) {
                synchronized(properties) {
                    properties.setProperty("cime.api.accessToken", accessToken)
                    properties.setProperty("cime.api.refreshToken", refreshToken)
                    Files.newOutputStream(file).use { properties.store(it, "OnAir streaming") }
                }
            }
        }
        adapters = AdapterRegistry(listOf(
            ChzzkAdapter(chzzk), YoutubeAdapter(value("youtube.key")),
            ToonationAdapter(debug) { id -> owners[StreamingPlatform.TOONATION to id] },
            SoopAdapter(debug, value("soop.donation-balloon").toBoolean()),
            TwitchAdapter(value("twitch.token")), WeflabAdapter(),
            CimeAdapter(settings) { logger.warn(it) }
        ))
        server.channelRegistrar.register(identifier)
    }

    private fun connectionKey(owner: UUID, platform: StreamingPlatform, field: String) =
        "connection.$owner.${platform.name}.$field"

    private fun persistConnection(owner: UUID, identity: StreamIdentity) {
        synchronized(properties) {
            properties.setProperty(connectionKey(owner, identity.platform, "id"), identity.channelId)
            properties.setProperty(connectionKey(owner, identity.platform, "display"), identity.displayName)
            Files.newOutputStream(settingsFile).use { properties.store(it, "OnAir streaming") }
        }
    }

    private fun removePersistedConnection(owner: UUID, platform: StreamingPlatform) {
        synchronized(properties) {
            properties.remove(connectionKey(owner, platform, "id"))
            properties.remove(connectionKey(owner, platform, "display"))
            Files.newOutputStream(settingsFile).use { properties.store(it, "OnAir streaming") }
        }
    }

    private fun loadConnections() {
        properties.stringPropertyNames().filter {
            it.startsWith("connection.") && it.endsWith(".id")
        }.forEach { key ->
            val parts = key.removePrefix("connection.").removeSuffix(".id").split(".")
            if (parts.size != 2) return@forEach
            val owner = runCatching { UUID.fromString(parts[0]) }.getOrNull() ?: return@forEach
            val platform = StreamingPlatform.parse(parts[1]) ?: return@forEach
            val channelId = properties.getProperty(key)?.takeIf(String::isNotBlank) ?: return@forEach
            val displayName = properties.getProperty(connectionKey(owner, platform, "display")).orEmpty()
            val identity = StreamIdentity(platform, channelId, displayName)
            identities[owner to platform] = identity
            owners[platform to channelId] = owner
        }
    }

    private fun send(owner: UUID, message: Message): Boolean {
        return server.getPlayer(owner).orElse(null)?.currentServer?.orElse(null)
            ?.sendPluginMessage(identifier, StreamProtocol.encode(message)) ?: false
    }

    private fun connected(owner: UUID, identity: StreamIdentity) {
        send(owner, Message(Type.CONNECTED, owner.toString(), identity.platform.name, identity.channelId, identity.displayName))
    }

    @Subscribe
    fun onPluginMessage(event: PluginMessageEvent) {
        if (event.identifier != identifier) return
        event.result = PluginMessageEvent.ForwardResult.handled()
        val source = event.source as? ServerConnection ?: return
        val packet = StreamProtocol.decode(event.data) ?: return
        val owner = packet.owner() ?: return
        if (source.player.uniqueId != owner) return
        val platform = packet.platform?.let(StreamingPlatform::parse)
        if (packet.type !in setOf(Type.READY, Type.CONNECT, Type.DISCONNECT)) return
        executor.execute {
            when (packet.type) {
                Type.READY -> restorePlayer(owner, source.player.username)
                Type.CONNECT -> {
                    if (platform == null) return@execute
                    val key = owner to platform
                    try {
                        val id = packet.channelId?.takeIf(String::isNotBlank) ?: error("채널 ID가 비어 있습니다.")
                        val claim = platform to id
                        check(owners[claim] == null || owners[claim] == owner) { "이미 다른 플레이어가 등록한 채널입니다." }
                        val old = sessions[key]
                        if (platform == StreamingPlatform.CHZZK) validateChzzk(id)
                        val session = adapters.get(platform).connect(owner, source.player.username, id, packet.displayName.orEmpty(), this)
                        val actual = platform to session.identity.channelId
                        if (owners[actual] != null && owners[actual] != owner) {
                            session.close()
                            error("이미 다른 플레이어가 등록한 채널입니다.")
                        }
                        try {
                            persistConnection(owner, session.identity)
                        } catch (error: Throwable) {
                            runCatching { session.close() }
                            throw error
                        }
                        val previousIdentity = identities.put(key, session.identity)
                        sessions[key] = session
                        if (previousIdentity != null && previousIdentity.channelId != session.identity.channelId) {
                            owners.remove(platform to previousIdentity.channelId, owner)
                        }
                        owners[actual] = owner
                        if (old != null) runCatching { old.close() }
                        connected(owner, session.identity)
                    } catch (error: Throwable) {
                        logger.warn("플랫폼 연결 실패", error)
                        send(owner, Message(Type.FAILURE, owner.toString(), platform.name, content = error.message ?: "연결에 실패했습니다."))
                    }
                }
                Type.DISCONNECT -> if (platform != null) {
                    closeSession(owner, platform)
                    val identity = identities.remove(owner to platform)
                    removePersistedConnection(owner, platform)
                    identity?.let { owners.remove(platform to it.channelId, owner) }
                    send(owner, Message(Type.DISCONNECTED, owner.toString(), platform.name))
                }
                else -> Unit
            }
        }
    }

    private fun validateChzzk(channelId: String) {
        val tag = value("chzzk.required-tag").trim()
        val title = value("chzzk.required-title").trim()
        if (tag.isEmpty() && title.isEmpty()) return
        val live = kotlinx.coroutines.runBlocking { chzzk.lives.status(channelId) }
        if (tag.isNotEmpty() && tag !in live.tags) {
            error("치지직 방송 태그에 필수 키워드가 없습니다. 현재 태그: ${live.tags.joinToString()}")
        }
        if (title.isNotEmpty() && !live.liveTitle.orEmpty().contains(title)) {
            error("치지직 방송 제목에 필수 키워드가 없습니다. 현재 제목: ${live.liveTitle.orEmpty()}")
        }
    }

    private fun closeSession(owner: UUID, platform: StreamingPlatform) {
        val session = sessions.remove(owner to platform) ?: return
        runCatching { session.close() }.onFailure { logger.warn("세션 종료 실패", it) }
    }

    private fun restorePlayer(owner: UUID, username: String) {
        identities.filterKeys { it.first == owner }.forEach { (key, identity) ->
            val active = sessions[key]
            if (active != null) {
                connected(owner, active.identity)
                return@forEach
            }
            runCatching {
                if (identity.platform == StreamingPlatform.CHZZK) validateChzzk(identity.channelId)
                val restored = adapters.get(identity.platform).connect(
                    owner, username, identity.channelId, identity.displayName, this
                )
                val claim = identity.platform to restored.identity.channelId
                check(owners[claim] == null || owners[claim] == owner) {
                    "이미 다른 플레이어가 등록한 채널입니다."
                }
                sessions[key] = restored
                owners[claim] = owner
                connected(owner, restored.identity)
            }.onFailure { error ->
                logger.warn("플랫폼 세션 복구 실패 (${identity.platform})", error)
                send(owner, Message(Type.FAILURE, owner.toString(), identity.platform.name,
                    content = error.message ?: "연결 복구에 실패했습니다."))
            }
        }
    }

    @Subscribe
    fun onServerConnected(event: ServerConnectedEvent) {
        val owner = event.player.uniqueId
        val username = event.player.username
        executor.execute { restorePlayer(owner, username) }
    }

    @Subscribe
    fun onDisconnect(event: DisconnectEvent) {
        val owner = event.player.uniqueId
        executor.execute { StreamingPlatform.entries.forEach { closeSession(owner, it) } }
    }

    @Subscribe
    fun onShutdown(event: ProxyShutdownEvent) {
        executor.execute {
            try {
                sessions.keys.toList().forEach { (owner, platform) -> closeSession(owner, platform) }
                if (::chzzk.isInitialized) runCatching { chzzk.close() }
            } finally {
                runCatching { NativeRuntime.shutdown() }
                    .onFailure { logger.warn("네이티브 런타임 종료 실패", it) }
            }
        }
        executor.shutdown()
        try {
            if (!executor.awaitTermination(15, TimeUnit.SECONDS)) {
                logger.warn("세션 종료 대기 시간이 초과되어 작업 실행기를 강제 종료합니다.")
                executor.shutdownNow()
            }
        } catch (error: InterruptedException) {
            executor.shutdownNow()
            Thread.currentThread().interrupt()
        }
    }

    override fun chat(ownerId: UUID, platform: StreamingPlatform, nickname: String?, content: String?) {
        send(ownerId, Message(Type.CHAT, ownerId.toString(), platform.name, nickname = nickname, content = content))
    }

    override fun donation(ownerId: UUID, platform: StreamingPlatform, nickname: String?, content: String?, amount: Double) {
        if (!amount.isFinite() || amount < 0.0) return
        send(ownerId, Message(Type.DONATION, ownerId.toString(), platform.name, nickname = nickname, content = content, amount = amount))
    }

    override fun subscription(ownerId: UUID, platform: StreamingPlatform, nickname: String?, month: Int, tier: Int, tierName: String?, content: String?) {
        send(ownerId, Message(Type.SUBSCRIPTION, ownerId.toString(), platform.name, nickname = nickname, content = content, month = month, tier = tier, tierName = tierName))
    }
}
