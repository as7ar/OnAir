package kr.astar.onair.runtime

import kr.astar.onair.runtime.skript.SkriptBridge

import net.kyori.adventure.text.minimessage.MiniMessage
import net.kyori.adventure.text.Component
import net.kyori.adventure.title.Title
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.plugin.java.JavaPlugin
import io.github.mrjimin.chzzk4k.Chzzk
import kotlinx.coroutines.runBlocking
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

internal class OnAirRuntime(private val plugin: JavaPlugin) : StreamEventSink {
    internal val settings = RuntimeSettings(plugin)
    private val messages = MessageCatalog(plugin)
    private val players = PlayerRepository(
        plugin.dataFolder.resolve("userdata"),
        plugin.config.getBoolean("스트리머.채팅", true),
        plugin.config.getBoolean("스트리머.후원-알림", true)
    )
    private val clientHud = ClientHudManager(plugin, players)
    private val ownership = ChannelOwnershipRepository(plugin.dataFolder.resolve("connection"))
    private val sessions = ConcurrentHashMap<Pair<UUID, StreamingPlatform>, ActiveSession>()
    private val proxyConnections = ConcurrentHashMap<Pair<UUID, StreamingPlatform>, StreamIdentity>()
    private val claimedChannels = ConcurrentHashMap<Pair<UUID, StreamingPlatform>, Set<String>>()
    private val connectionVersions = ConcurrentHashMap<Pair<UUID, StreamingPlatform>, AtomicLong>()
    private val connectionExecutor: ExecutorService = Executors.newFixedThreadPool(3) { task ->
        Thread(task, "OnAir-Platform-Connection").apply { isDaemon = true }
    }
    private lateinit var adapters: AdapterRegistry
    private lateinit var chzzk: Chzzk
    private lateinit var commandRegistry: RuntimeCommandRegistry
    private lateinit var velocity: VelocityBridge
    internal val proxyEnabled get() = plugin.config.getBoolean("velocity.enabled", false)
    private val lastReceived = ConcurrentHashMap<Pair<UUID, StreamingPlatform>, java.time.Instant>()
    private var placeholder: AutoCloseable? = null
    @Volatile
    private var stopped = false

    fun start() {
        plugin.saveDefaultConfig()
        plugin.config.options().copyDefaults(true)
        plugin.saveConfig()
        plugin.saveResource("locale/Bundle_ko_KR.properties", false)
        plugin.saveResource("locale/locales.list", false)
        plugin.saveResource("command.yml", false)
        messages.load()
        clientHud.register()
        chzzk = createChzzkClient()
        adapters = AdapterRegistry(listOf(
            ChzzkAdapter(chzzk),
            YoutubeAdapter(settings.youtubeKey),
            ToonationAdapter(settings.debug) { channelId ->
                if (proxyEnabled) proxyConnections.entries.firstOrNull {
                    it.key.second == StreamingPlatform.TOONATION && it.value.channelId == channelId
                }?.key?.first else ownership.owner(StreamingPlatform.TOONATION, channelId)
            },
            SoopAdapter(settings.debug, settings.soopBalloonAsWon),
            TwitchAdapter(settings.twitchToken),
            WeflabAdapter(),
            CimeAdapter(settings) { plugin.logger.warning(it) }
        ))
        Bukkit.getPluginManager().registerEvents(PlayerLifecycleListener(), plugin)
        runCatching { SkriptBridge(plugin).register() }
            .onFailure { plugin.logger.warning("Skript 연동 초기화에 실패했습니다: ${it.message}") }
        commandRegistry = RuntimeCommandRegistry(plugin, messages, settings, this, players)
        commandRegistry.register()
        if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) {
            placeholder = runCatching {
                OnAirPlaceholder(plugin, this, ownership).also {
                    check(it.register()) { "PlaceholderAPI 확장이 등록되지 못했습니다." }
                    plugin.logger.info("PlaceholderAPI 확장이 등록되었습니다.")
                }
            }.onFailure { plugin.logger.warning("PlaceholderAPI 연동 초기화에 실패했습니다: ${it.message}") }
                .getOrNull()
        }
        velocity = VelocityBridge(plugin, this).also(VelocityBridge::register)
        plugin.logger.info("OnAir runtime started.")
        printBanner()
    }

    private fun printBanner() {
        val art = listOf(
            " ██████╗ ███╗   ██╗ █████╗ ██╗██████╗ ",
            "██╔═══██╗████╗  ██║██╔══██╗██║██╔══██╗",
            "██║   ██║██╔██╗ ██║███████║██║██████╔╝",
            "██║   ██║██║╚██╗██║██╔══██║██║██╔══██╗",
            "╚██████╔╝██║ ╚████║██║  ██║██║██║  ██║",
            " ╚═════╝ ╚═╝  ╚═══╝╚═╝  ╚═╝╚═╝╚═╝  ╚═╝"
        )
        val miniMessage = MiniMessage.miniMessage()
        val console = Bukkit.getConsoleSender()
        art.forEach { line ->
            console.sendMessage(miniMessage.deserialize("<gradient:#E7B0B0:#BA4242>$line</gradient>"))
        }
        console.sendMessage(miniMessage.deserialize(
            "<gradient:#E7B0B0:#BA4242>Version ${plugin.description.version} | ${plugin.description.authors.joinToString(", ")}</gradient>"
        ))
    }

    private fun createChzzkClient(): Chzzk {
        val config = plugin.config
        val clientId = config.getString("chzzk.client.id").orEmpty()
        val clientSecret = config.getString("chzzk.client.secret").orEmpty()
        val accessToken = config.getString("chzzk.api.accessToken").orEmpty()
        val refreshToken = config.getString("chzzk.api.refreshToken").orEmpty()
        val nidSes = config.getString("chzzk.cookie.ses").orEmpty()
        val nidAut = config.getString("chzzk.cookie.aut").orEmpty()

        return Chzzk {
            debug = settings.debug
            if (clientId.isNotBlank() && clientSecret.isNotBlank()) apiKey(clientId, clientSecret)
            if (accessToken.isNotBlank()) oauth(accessToken, refreshToken.takeIf(String::isNotBlank))
            if (nidAut.isNotBlank() && nidSes.isNotBlank()) cookies(nidAut, nidSes)
        }
    }

    fun connect(player: Player, platform: StreamingPlatform, channelId: String, displayHint: String = ""): CompletableFuture<StreamIdentity> {
        check(!stopped) { "OnAir가 종료 중입니다." }
        require(channelId.isNotBlank()) { "채널 ID가 비어 있습니다." }
        require(settings.isPlatformEnabled(platform)) { "${platform.koreanName} 플랫폼이 비활성화되어 있습니다." }

        val playerId = player.uniqueId
        val playerName = player.name
        val key = playerId to platform
        val owner = if (proxyEnabled) null else ownership.owner(platform, channelId)
        require(owner == null || owner == playerId) { "이미 다른 플레이어가 등록한 채널입니다." }
        val version = connectionVersions.computeIfAbsent(key) { AtomicLong() }.incrementAndGet()

        return CompletableFuture.supplyAsync({
            if (platform == StreamingPlatform.CHZZK) validateChzzk(channelId)
            adapters.get(platform).connect(playerId, playerName, channelId, displayHint, this)
        }, connectionExecutor).thenCompose { session ->
            onMainThread {
                try {
                    check(!stopped) { "OnAir가 종료 중입니다." }
                    val onlinePlayer = Bukkit.getPlayer(playerId)
                        ?: error("플레이어가 접속 중이 아닙니다.")
                    val identity = session.identity
                    check(connectionVersions[key]?.get() == version) { "연결 요청이 취소되었습니다." }
                    val claimed = setOf(identity.channelId)
                    val conflictingOwner = if (proxyEnabled) null else claimed.firstNotNullOfOrNull { id ->
                        ownership.owner(platform, id)?.takeIf { it != playerId }
                    }
                    check(conflictingOwner == null) { "이미 다른 플레이어가 등록한 채널입니다." }

                    val previous = sessions.put(key, session)
                    previous?.let { runCatching { it.close() } }
                    if (proxyEnabled) {
                        proxyConnections[key] = identity
                        velocity.registerConnection(onlinePlayer, identity)
                    } else {
                        val previousIdentity = players.channel(playerId, platform)
                        val previousClaims = claimedChannels[key].orEmpty() + listOfNotNull(previousIdentity?.channelId) +
                            (if (owner == playerId) setOf(channelId) else emptySet())
                        players.putConnection(playerId, identity)
                        try {
                            claimed.forEach { ownership.claim(platform, it, playerId) }
                        } catch (error: Throwable) {
                            if (previousIdentity == null) players.removeConnection(playerId, platform)
                            else players.putConnection(playerId, previousIdentity)
                            claimed.filterNot { it in previousClaims }.forEach { id ->
                                runCatching { ownership.release(platform, id, playerId) }
                            }
                            sessions.remove(key, session)
                            throw error
                        }
                        claimedChannels[key] = claimed
                        (previousClaims - claimed).forEach { id ->
                            runCatching { ownership.release(platform, id, playerId) }
                                .onFailure { plugin.logger.warning("이전 채널 소유권 해제에 실패했습니다: ${it.message}") }
                        }
                    }
                    Bukkit.getPluginManager().callEvent(StreamConnectedEvent(onlinePlayer, identity))
                    messages.sendRaw(onlinePlayer, "<green>${settings.platformName(platform)} 연결되었습니다: ${identity.displayName}</green>")
                    identity
                } catch (error: Throwable) {
                    sessions.remove(key, session)
                    if (proxyEnabled) proxyConnections.remove(key, session.identity)
                    runCatching { session.close() }
                    throw error
                }
            }.also { future ->
                future.whenComplete { _, error ->
                    if (error != null) runCatching { session.close() }
                }
            }
        }
    }

    fun reportConnectionFailure(playerId: UUID, error: Throwable) {
        val cause = generateSequence(error) { it.cause }.last()

        plugin.logger.warning(
            "플랫폼 연결 요청이 실패했습니다: ${cause.message ?: cause.javaClass.simpleName}"
        )

        onMainThread {
            Bukkit.getPlayer(playerId)?.let { player ->
                cause.message
                    ?.takeIf(String::isNotBlank)
                    ?.let { messages.sendRaw(player, "<red>$it</red>") }
            }
        }
    }

    private fun <T> onMainThread(action: () -> T): CompletableFuture<T> {
        val result = CompletableFuture<T>()
        val task = Runnable {
            runCatching(action).fold(result::complete, result::completeExceptionally)
        }
        if (Bukkit.isPrimaryThread()) task.run()
        else runCatching { Bukkit.getScheduler().runTask(plugin, task) }
            .onFailure(result::completeExceptionally)
        return result
    }

    private fun validateChzzk(channelId: String) {
        if (!settings.chzzkTagRequired && !settings.chzzkTitleRequired) return
        val live = runBlocking { chzzk.lives.status(channelId) }
        if (settings.chzzkTagRequired && settings.chzzkTagKeyword !in live.tags) {
            error("치지직 방송 태그에 필수 키워드가 없습니다. 현재 태그: ${live.tags.joinToString()}")
        }
        if (settings.chzzkTitleRequired && !live.liveTitle.orEmpty().contains(settings.chzzkTitleKeyword)) {
            error("치지직 방송 제목에 필수 키워드가 없습니다. 현재 제목: ${live.liveTitle.orEmpty()}")
        }
    }

    fun disconnect(playerId: UUID, platform: StreamingPlatform): Boolean {
        lastReceived.remove(playerId to platform)
        val key = playerId to platform
        connectionVersions.computeIfAbsent(key) { AtomicLong() }.incrementAndGet()
        val session = sessions.remove(key)
        val identity = session?.identity ?: (if (proxyEnabled) proxyConnections[key] else players.channel(playerId, platform)) ?: return false
        runCatching { session?.close() }.onFailure { plugin.logger.warning("세션 종료 실패: ${it.message}") }
        if (proxyEnabled) {
            proxyConnections.remove(key)
            Bukkit.getPlayer(playerId)?.let { velocity.disconnect(it, platform) }
        } else {
            runCatching { players.removeConnection(playerId, platform) }
                .onFailure { plugin.logger.warning("플레이어 연결 정보 삭제에 실패했습니다: ${it.message}") }
            val releasedClaims = claimedChannels.remove(key).orEmpty() + identity.channelId
            releasedClaims.forEach { id ->
                runCatching { ownership.release(platform, id, playerId) }
                    .onFailure { plugin.logger.warning("채널 소유권 해제에 실패했습니다: ${it.message}") }
            }
        }
        Bukkit.getPlayer(playerId)?.let { Bukkit.getPluginManager().callEvent(StreamDisconnectedEvent(it, identity)) }
        return true
    }

    private fun suspendPlayer(playerId: UUID) {
        StreamingPlatform.entries.forEach { platform ->
            val key = playerId to platform
            connectionVersions.computeIfAbsent(key) { AtomicLong() }.incrementAndGet()
            sessions.remove(key)?.let { session ->
                runCatching { session.close() }.onFailure { plugin.logger.warning("세션 종료 실패: ${it.message}") }
            }
        }
    }

    internal fun proxyConnected(playerId: UUID, identity: StreamIdentity) {
        val player = Bukkit.getPlayer(playerId) ?: return
        val key = playerId to identity.platform
        val previous = proxyConnections.put(key, identity)
        if (previous == identity) return
        Bukkit.getPluginManager().callEvent(StreamConnectedEvent(player, identity))
        messages.sendRaw(player, "<green>${settings.platformName(identity.platform)} 연결되었습니다: ${identity.displayName}</green>")
    }

    internal fun proxySyncFailed(playerId: UUID, platform: StreamingPlatform) {
        Bukkit.getPlayer(playerId)?.let { player ->
            messages.sendRaw(player, "<red>${settings.platformName(platform)} 연결 복구에 실패했습니다. 다시 등록해주세요.</red>")
        }
    }

    internal fun proxyRegistrationFailed(playerId: UUID, platform: StreamingPlatform) {
        val key = playerId to platform
        connectionVersions.computeIfAbsent(key) { AtomicLong() }.incrementAndGet()
        val identity = proxyConnections.remove(key) ?: return
        sessions.remove(key)?.let { session ->
            runCatching { session.close() }.onFailure { plugin.logger.warning("세션 종료 실패: ${it.message}") }
        }
        Bukkit.getPlayer(playerId)?.let { player ->
            Bukkit.getPluginManager().callEvent(StreamDisconnectedEvent(player, identity))
            messages.sendRaw(player, "<red>${settings.platformName(platform)} 연결 정보를 프록시에 저장하지 못했습니다.</red>")
        }
    }

    internal fun proxyDisconnected(playerId: UUID, platform: StreamingPlatform) {
        val identity = proxyConnections.remove(playerId to platform) ?: return
        Bukkit.getPlayer(playerId)?.let { Bukkit.getPluginManager().callEvent(StreamDisconnectedEvent(it, identity)) }
    }

    private fun detachProxyPlayer(playerId: UUID) {
        StreamingPlatform.entries.forEach { platform ->
            val key = playerId to platform
            val identity = proxyConnections.remove(key) ?: return@forEach
            sessions.remove(key)?.let { session ->
                runCatching { session.close() }.onFailure { plugin.logger.warning("세션 종료 실패: ${it.message}") }
            }
            Bukkit.getPlayer(playerId)?.let { Bukkit.getPluginManager().callEvent(StreamDisconnectedEvent(it, identity)) }
        }
    }

    private val restoringConnections = ConcurrentHashMap.newKeySet<Pair<UUID, StreamingPlatform>>()

    internal fun restoreProxyConnection(player: Player, identity: StreamIdentity) {
        val key = player.uniqueId to identity.platform
        if (sessions.containsKey(key) || !restoringConnections.add(key)) return
        connect(player, identity.platform, identity.channelId, identity.displayName).whenComplete { _, error ->
            restoringConnections.remove(key)
            if (error != null) {
                plugin.logger.warning("프록시 연결 복구 실패 (${identity.platform}): ${error.cause?.message ?: error.message}")
                dispatch(player.uniqueId) { proxySyncFailed(player.uniqueId, identity.platform) }
            }
        }
    }

    fun disconnectAll(playerId: UUID) = StreamingPlatform.entries.forEach { disconnect(playerId, it) }
    fun lastReceived(playerId: UUID, platform: StreamingPlatform): java.time.Instant? =
        lastReceived[playerId to platform]

    fun connections(playerId: UUID) = if (proxyEnabled) {
        proxyConnections.filterKeys { it.first == playerId }.values.toList()
    } else players.connections(playerId)
    fun preferences(playerId: UUID) = players.preferences(playerId)
    fun updatePreference(playerId: UUID, path: String, value: Any?) = players.update(playerId, path, value)
    fun openUserSettings(player: Player) = clientHud.openUserSettings(player)
    fun openAdminSettings(player: Player) = clientHud.openAdminSettings(player)
    fun updateHudPosition(player: Player, position: String) = clientHud.updatePosition(player, position)
    fun identity(playerId: UUID, platform: StreamingPlatform) =
        if (proxyEnabled) proxyConnections[playerId to platform] else players.channel(playerId, platform)
    fun owner(channelId: String): UUID? = if (proxyEnabled) {
        proxyConnections.entries.firstOrNull { it.value.channelId == channelId }?.key?.first
    } else ownership.owner(channelId)

    fun stop() {
        if (stopped) return
        stopped = true
        sessions.values.toList().forEach { runCatching { it.close() } }
        sessions.clear()
        connectionExecutor.shutdownNow()
        if (::commandRegistry.isInitialized) commandRegistry.close()
        placeholder?.close()
        placeholder = null
        if (::velocity.isInitialized) velocity.close()
        clientHud.close()
        messages.close()
        if (::chzzk.isInitialized) {
            runCatching { chzzk.close() }
        }
        plugin.logger.info("OnAir runtime stopped.")
    }

    override fun chat(ownerId: UUID, platform: StreamingPlatform, nickname: String?, content: String?) {
        dispatch(ownerId) { player ->
            lastReceived[ownerId to platform] = java.time.Instant.now()
            val identity = this.identity(ownerId, platform)
            val payload = StreamMessage(ownerId, platform, nickname, content)
            val preference = players.preferences(ownerId)
            if (preference.chatEnabled) {
                val formatted = formatMessage(settings.chatFormat, settings, platform, identity?.displayName.orEmpty(), payload.nickname, content)
                val hudRecipients = clientHud.sendChat(player, preference.audience, formatted)
                deliver(player, preference.audience, formatted, hudRecipients)
            }
            Bukkit.getPluginManager().callEvent(StreamChatEvent(player, payload))
        }
    }

    override fun donation(ownerId: UUID, platform: StreamingPlatform, nickname: String?, content: String?, amount: Double) {
        if (!amount.isFinite() || amount </*=*/ 0.0) return
        dispatch(ownerId) { player ->
            lastReceived[ownerId to platform] = java.time.Instant.now()
            val identity = this.identity(ownerId, platform)
            val resolvedName = nickname
            val payload = StreamDonation(ownerId, platform, resolvedName, content, amount)
            val preference = players.preferences(ownerId)
            if (preference.donationEnabled) {
                val formatted = formatMessage(settings.donationFormat, settings, platform, identity?.displayName.orEmpty(), resolvedName, content, amount)
                val title = if (settings.donationTitleEnabled) {
                    formatMessage(settings.donationTitleFormat, settings, platform, identity?.displayName.orEmpty(), resolvedName, content, amount)
                } else null
                if (title != null) player.showTitle(Title.title(Component.empty(), title))
                val hudRecipients = clientHud.sendDonation(player, preference.audience, formatted, title)
                deliver(player, preference.audience, formatted, hudRecipients)
                executeDonationCommand(player, payload)
            }
            Bukkit.getPluginManager().callEvent(StreamDonationEvent(player, payload))
        }
    }

    override fun subscription(
        ownerId: UUID,
        platform: StreamingPlatform,
        nickname: String?,
        month: Int,
        tier: Int,
        tierName: String?,
        content: String?
    ) {
        dispatch(ownerId) { player ->
            lastReceived[ownerId to platform] = java.time.Instant.now()
            val payload = StreamSubscription(ownerId, platform, nickname, month, tier, tierName, content)
            Bukkit.getPluginManager().callEvent(StreamSubscriptionEvent(player, payload))
        }
    }

    private fun executeDonationCommand(player: Player, donation: StreamDonation) {
        val configured = settings.donationCommand(donation.amount) ?: return
        if (configured.isBlank() || configured == "(console:)명령어") return
        val nickname = donation.nickname ?: settings.anonymousName
        val (console, command) = renderCommand(configured, mapOf(
            "{player}" to player.name,
            "{user}" to nickname,
            "{nick}" to nickname,
            "{paid}" to formatAmount(donation.amount),
            "{msg}" to donation.content.orEmpty()
        ))
        if (console) Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command)
        else {
            val wasOp = player.isOp
            try { player.isOp = true; player.performCommand(command) } finally { player.isOp = wasOp }
        }
    }

    private fun deliver(
        player: Player,
        audience: NotificationAudience,
        component: Component,
        excluded: Set<UUID> = emptySet()
    ) {
        val recipients = if (audience == NotificationAudience.SERVER) Bukkit.getOnlinePlayers() else listOf(player)
        recipients.filterNot { it.uniqueId in excluded }.forEach { it.sendMessage(component) }
    }

    private fun dispatch(ownerId: UUID, action: (Player) -> Unit) {
        if (stopped) return
        val task = Runnable {
            if (!stopped) Bukkit.getPlayer(ownerId)?.takeIf(Player::isOnline)?.let(action)
        }
        if (Bukkit.isPrimaryThread()) task.run()
        else runCatching { Bukkit.getScheduler().runTask(plugin, task) }
            .onFailure { plugin.logger.warning("메인 스레드 이벤트 예약에 실패했습니다: ${it.message}") }
    }

    private inner class PlayerLifecycleListener : Listener {
        @EventHandler
        fun onJoin(event: PlayerJoinEvent) {
            Bukkit.getScheduler().runTaskLater(plugin, Runnable {
                if (stopped || !event.player.isOnline) return@Runnable
                if (proxyEnabled) {
                    velocity.ready(event.player)
                    return@Runnable
                }
                players.connections(event.player.uniqueId).forEach { identity ->
                    runCatching { connect(event.player, identity.platform, identity.channelId, identity.displayName) }
                        .onFailure { plugin.logger.warning("재연결 요청 실패 (${identity.platform}): ${it.message}") }
                        .onSuccess { future -> future.whenComplete { _, error ->
                            if (error != null) plugin.logger.warning("재연결 실패 (${identity.platform}): ${error.cause?.message ?: error.message}")
                        } }
                }
            }, 1L)
        }

        @EventHandler
        fun onQuit(event: PlayerQuitEvent) {
            if (proxyEnabled) detachProxyPlayer(event.player.uniqueId)
            else suspendPlayer(event.player.uniqueId)
            StreamingPlatform.entries.forEach { lastReceived.remove(event.player.uniqueId to it) }
        }
    }
}
