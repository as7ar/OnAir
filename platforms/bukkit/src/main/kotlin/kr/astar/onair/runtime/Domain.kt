package kr.astar.onair.runtime

import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.HandlerList
import org.bukkit.event.player.PlayerEvent
import java.time.Instant
import java.util.UUID
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

enum class StreamingPlatform(val aliases: Set<String>, val koreanName: String, val englishName: String) {
    CHZZK(setOf("chzzk", "치지직"), "치지직", "Chzzk"),
    YOUTUBE(setOf("youtube", "유튜브"), "유튜브", "YouTube"),
    TOONATION(setOf("toonation", "투네이션"), "투네이션", "Toonation"),
    SOOP(setOf("soop", "숲"), "숲", "SOOP"),
    TWITCH(setOf("twitch", "트위치"), "트위치", "Twitch"),
    WEFLAB(setOf("weflab", "위플랩"), "위플랩", "Weflab"),
    CIME(setOf("cime", "씨미"), "씨미", "CIME");

    companion object {
        fun parse(value: String): StreamingPlatform? {
            val normalized = value.trim().lowercase(Locale.ROOT)
            if (normalized.isEmpty()) return null
            return entries.firstOrNull { platform ->
                normalized == platform.name.lowercase(Locale.ROOT) ||
                    normalized == platform.englishName.lowercase(Locale.ROOT) ||
                    platform.aliases.any { normalized == it.lowercase(Locale.ROOT) }
            }
        }
    }
}

enum class NotificationAudience { OWNER, SERVER }

data class StreamIdentity(
    val platform: StreamingPlatform,
    val channelId: String,
    val displayName: String
)

data class StreamMessage(
    val ownerId: UUID,
    val platform: StreamingPlatform,
    val nickname: String?,
    val content: String?
)

data class StreamDonation(
    val ownerId: UUID,
    val platform: StreamingPlatform,
    val nickname: String?,
    val content: String?,
    val amount: Double
)

data class StreamSubscription(
    val ownerId: UUID,
    val platform: StreamingPlatform,
    val nickname: String?,
    val month: Int,
    val tier: Int,
    val tierName: String?,
    val content: String?
)

class ActiveSession(
    val identity: StreamIdentity,
    val connectedAt: Instant = Instant.now(),
    private val closeAction: () -> Unit
) : AutoCloseable {
    private val closed = AtomicBoolean(false)

    override fun close() {
        if (closed.compareAndSet(false, true)) closeAction()
    }
}

class StreamConnectedEvent(player: Player, val identity: StreamIdentity) : PlayerEvent(player) {
    override fun getHandlers() = HANDLERS
    companion object {
        private val HANDLERS = HandlerList()
        @JvmStatic fun getHandlerList() = HANDLERS
    }
}

class StreamDisconnectedEvent(player: Player, val identity: StreamIdentity) : PlayerEvent(player) {
    override fun getHandlers() = HANDLERS
    companion object {
        private val HANDLERS = HandlerList()
        @JvmStatic fun getHandlerList() = HANDLERS
    }
}

class StreamChatEvent(player: Player, val message: StreamMessage) : PlayerEvent(player) {
    override fun getHandlers() = HANDLERS
    companion object {
        private val HANDLERS = HandlerList()
        @JvmStatic fun getHandlerList() = HANDLERS
    }
}

class StreamDonationEvent(player: Player, val donation: StreamDonation) : PlayerEvent(player) {
    override fun getHandlers() = HANDLERS
    companion object {
        private val HANDLERS = HandlerList()
        @JvmStatic fun getHandlerList() = HANDLERS
    }
}

class StreamSubscriptionEvent(player: Player, val subscription: StreamSubscription) : PlayerEvent(player) {
    override fun getHandlers() = HANDLERS
    companion object {
        private val HANDLERS = HandlerList()
        @JvmStatic fun getHandlerList() = HANDLERS
    }
}
