package kr.astar.onair.runtime

import io.github.mrjimin.chzzk4k.Chzzk
import io.github.mrjimin.chzzk4k.chat.socket.ChatEvent
import io.github.mrjimin.chzzk4k.chat.socket.chatSocket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kr.astar.api.cimeLiv.CimeBuilder
import kr.astar.api.cimeLiv.CimeChat
import kr.astar.api.cimeLiv.CimeDonation
import kr.astar.api.cimeLiv.CimeEventListener
import kr.astar.api.cimeLiv.CimeSubscription
import kr.astar.api.soopliv.SoopBuilder
import kr.astar.api.soopliv.data.Chat as SoopChat
import kr.astar.api.soopliv.data.Donate as SoopDonate
import kr.astar.api.soopliv.soop.SoopApi
import kr.astar.api.soopliv.soop.listener.SoopEventListener
import kr.astar.api.toonLiv.Toonation
import kr.astar.api.toonLiv.ToonationBuilder
import kr.astar.api.toonLiv.data.Donation as ToonationDonation
import kr.astar.api.toonLiv.listener.ToonationEventListener
import kr.astar.api.twitchLiv.TwitchBuilder
import kr.astar.api.twitchLiv.data.Bits
import kr.astar.api.twitchLiv.data.Chat as TwitchChat
import kr.astar.api.twitchLiv.listener.TwitchEventListener
import kr.astar.api.utubeLiv.YouTubeBuilder
import kr.astar.api.utubeLiv.data.Chatting
import kr.astar.api.utubeLiv.data.SuperChat
import kr.astar.api.utubeLiv.data.SuperSticker
import kr.astar.api.utubeLiv.listener.YouTubeEventListener
import kr.astar.api.weflabLiv.WeflabBuilder
import kr.astar.api.weflabLiv.data.alert.Donation as WeflabDonation
import kr.astar.api.weflabLiv.listener.WeflabListener as WeflabEventListener
import java.util.UUID

interface PlatformAdapter {
    val platform: StreamingPlatform
    fun connect(playerId: UUID, playerName: String, channelId: String, displayHint: String, sink: StreamEventSink): ActiveSession
}

interface StreamEventSink {
    fun chat(ownerId: UUID, platform: StreamingPlatform, nickname: String?, content: String?)
    fun donation(ownerId: UUID, platform: StreamingPlatform, nickname: String?, content: String?, amount: Double)
    fun subscription(ownerId: UUID, platform: StreamingPlatform, nickname: String?, month: Int, tier: Int, tierName: String?, content: String?)
}

class AdapterRegistry(adapters: Collection<PlatformAdapter>) {
    private val byPlatform = adapters.also { entries ->
        require(entries.map(PlatformAdapter::platform).distinct().size == entries.size) { "플랫폼 어댑터가 중복 등록되었습니다." }
    }.associateBy(PlatformAdapter::platform)
    fun get(platform: StreamingPlatform) = requireNotNull(byPlatform[platform]) { "지원하지 않는 플랫폼입니다: $platform." }
}

class ChzzkAdapter(private val client: Chzzk) : PlatformAdapter {
    override val platform = StreamingPlatform.CHZZK

    override fun connect(playerId: UUID, playerName: String, channelId: String, displayHint: String, sink: StreamEventSink): ActiveSession {
        val channel = runBlocking { client.channels.get(channelId) }
        val chat = client.chatSocket(channelId, autoReconnect = true)
        val eventScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        eventScope.launch(start = CoroutineStart.UNDISPATCHED) {
            chat.events.collect { event ->
                when (event) {
                    is ChatEvent.Message -> {
                        val message = event.message
                        sink.chat(
                            playerId,
                            platform,
                            message.profile?.nickname?.takeIf(String::isNotBlank),
                            message.content
                        )
                    }
                    is ChatEvent.Donation -> {
                        val message = event.message
                        sink.donation(
                            playerId,
                            platform,
                            message.profile?.nickname?.takeIf(String::isNotBlank),
                            message.content,
                            event.amount.toDouble()
                        )
                    }
                    is ChatEvent.Failure -> Unit
                    is ChatEvent.Connected, is ChatEvent.Closed, is ChatEvent.Subscription, is ChatEvent.RecentChats -> Unit
                }
            }
        }

        try {
            runBlocking { chat.connect() }
        } catch (error: Throwable) {
            eventScope.cancel()
            chat.close()
            throw error
        }

        return ActiveSession(StreamIdentity(platform, channelId, channel.channelName)) {
            eventScope.cancel()
            chat.close()
        }
    }
}

class SoopAdapter(private val debug: Boolean, private val balloon: Boolean) : PlatformAdapter {
    override val platform = StreamingPlatform.SOOP

    override fun connect(playerId: UUID, playerName: String, channelId: String, displayHint: String, sink: StreamEventSink): ActiveSession {
        val live = SoopApi.getPlayerLive(channelId, debug) ?: error("SOOP 방송 정보를 찾을 수 없습니다.")
        val listener = object : SoopEventListener() {
            override fun onChat(chat: SoopChat) {
                sink.chat(playerId, platform, chat.user.nickname, chat.message)
            }
            override fun onDonation(donate: SoopDonate) {
                sink.donation(playerId, platform, donate.donator.nickname, donate.message, donate.amount.toDouble())
            }
        }
        val socket = SoopBuilder().setID(channelId).enableBalloon(balloon)
            .setUser(mapOf("nickname" to live.BJNICK(), "tag" to playerName))
            .setListener(listener).build(debug)
        return ActiveSession(StreamIdentity(platform, channelId, live.BJNICK())) { socket.kill() }
    }
}

class ToonationAdapter(
    private val debug: Boolean,
    private val resolveOwner: (String) -> UUID?
) : PlatformAdapter {
    override val platform = StreamingPlatform.TOONATION

    override fun connect(playerId: UUID, playerName: String, channelId: String, displayHint: String, sink: StreamEventSink): ActiveSession {
        val display = "투네이션"
        val listener = object : ToonationEventListener {
            override fun onDonation(donation: ToonationDonation) {
                val owner = resolveOwner(donation.alertBox) ?: return
                if (owner != playerId) return
                sink.donation(owner, platform, donation.nickName, donation.comment, donation.amount.toDouble())
            }
        }
        val client = ToonationBuilder().setDebug(debug).setKey(channelId).addListener(listener).build()
            ?: error("투네이션 연결을 생성하지 못했습니다.")
        return ActiveSession(StreamIdentity(platform, channelId, display)) { client.close() }
    }
}

class TwitchAdapter(private val token: String) : PlatformAdapter {
    override val platform = StreamingPlatform.TWITCH

    override fun connect(playerId: UUID, playerName: String, channelId: String, displayHint: String, sink: StreamEventSink): ActiveSession {
        require(token.isNotBlank()) { "트위치 인증 토큰이 설정되지 않았습니다." }
        val listener = object : TwitchEventListener {
            override fun onChat(chat: TwitchChat) {
                sink.chat(playerId, platform, chat.displayName(), chat.message())
            }

            override fun onBitsEvent(bits: Bits) {
                sink.donation(playerId, platform, bits.userName(), bits.message(), bits.bits().toDouble())
            }
        }
        val client = TwitchBuilder().apply {
            id = channelId
            TOKEN = token
            addListener(listener)
        }.build()
        val display = runCatching { client.fetchChannelName() }.getOrElse {
            runCatching { client.shutdown() }
            throw it
        }
        return ActiveSession(StreamIdentity(platform, channelId, display)) { client.shutdown() }
    }
}

class YoutubeAdapter(private val apiKey: String) : PlatformAdapter {
    override val platform = StreamingPlatform.YOUTUBE

    override fun connect(playerId: UUID, playerName: String, channelId: String, displayHint: String, sink: StreamEventSink): ActiveSession {
        require(apiKey.isNotBlank()) { "유튜브 API 키가 설정되지 않았습니다." }
        val listener = object : YouTubeEventListener {
            override fun onChat(chat: Chatting) {
                sink.chat(playerId, platform, chat.author().name, chat.message)
            }
            override fun onSuperChat(superChat: SuperChat) {
                val amount = superChat.amount.toDonationAmount() ?: return
                sink.donation(playerId, platform, superChat.author().name, superChat.message, amount)
            }
            override fun onSuperSticker(superSticker: SuperSticker) {
                val amount = superSticker.amount.toDonationAmount() ?: return
                sink.donation(playerId, platform, superSticker.author().name, "", amount)
            }
        }
        val client = YouTubeBuilder().setApiKey(apiKey).setVideoId(channelId).addListener(listener).build()
            ?: error("유튜브 방송을 찾을 수 없습니다.")
        val info = runCatching { client.channelInfo() }.getOrElse {
            runCatching { client.close() }
            throw it
        } ?: run {
            runCatching { client.close() }
            error("유튜브 채널 정보를 가져오지 못했습니다.")
        }
        return ActiveSession(StreamIdentity(platform, channelId, info.channelName)) { client.close() }
    }
}

class WeflabAdapter : PlatformAdapter {
    override val platform = StreamingPlatform.WEFLAB

    override fun connect(playerId: UUID, playerName: String, channelId: String, displayHint: String, sink: StreamEventSink): ActiveSession {
        val listener = object : WeflabEventListener {
            override fun onDonation(donation: WeflabDonation) {
                sink.donation(playerId, platform, donation.user.nickname, donation.content, donation.amount.toDouble())
            }
        }
        val client = WeflabBuilder(channelId).addListener(listener).build()
        val display = displayHint.ifBlank { client.streamerData.id }
        return ActiveSession(StreamIdentity(platform, client.idx, display)) { client.close() }
    }
}

class CimeAdapter(
    private val settings: StreamingSettings,
    private val warn: (String) -> Unit
) : PlatformAdapter {
    override val platform = StreamingPlatform.CIME

    override fun connect(playerId: UUID, playerName: String, channelId: String, displayHint: String, sink: StreamEventSink): ActiveSession {
        require(settings.cimeAccessToken.isNotBlank()) { "씨미 액세스 토큰이 설정되지 않았습니다." }
        require(settings.cimeClientId.isNotBlank() && settings.cimeClientSecret.isNotBlank()) {
            "씨미 Client ID와 Client Secret이 설정되지 않았습니다."
        }

        val client = CimeBuilder()
            .setAccessToken(settings.cimeAccessToken)
            .setRefresh(settings.cimeClientId, settings.cimeClientSecret, settings.cimeRefreshToken)
            .addListener(object : CimeEventListener {
                override fun onChat(chat: CimeChat) {
                    if (chat.channelId == channelId) {
                        sink.chat(playerId, platform, chat.nickname, chat.message)
                    }
                }

                override fun onDonation(donation: CimeDonation) {
                    if (donation.channelId == channelId) {
                        sink.donation(playerId, platform, donation.nickname, donation.message, donation.amount.toDouble())
                    }
                }

                override fun onSubscription(subscription: CimeSubscription) {
                    if (subscription.channelId == channelId) {
                        sink.subscription(
                            playerId, platform, subscription.nickname, subscription.month,
                            subscription.tier, subscription.tierName, subscription.message
                        )
                    }
                }

                override fun onTokenRefresh(accessToken: String, refreshToken: String) {
                    settings.updateCimeTokens(accessToken, refreshToken)
                }

                override fun onError(error: Exception) {
                    warn("씨미 연결 오류: ${error.message}")
                }
            })
            .build()

        return ActiveSession(StreamIdentity(platform, channelId, displayHint.ifBlank { channelId })) {
            client.close()
        }
    }
}

private fun String.toDonationAmount(): Double? =
    replace(",", "").replace(Regex("[^0-9.\\-]"), "").toDoubleOrNull()
