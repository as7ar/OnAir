package kr.astar.onair.core.events

import kr.astar.onair.runtime.StreamingPlatform
import java.math.BigDecimal
import java.time.Instant

sealed interface StreamEvent {
    val platform: StreamingPlatform
    val channelId: String
    val occurredAt: Instant
}

data class ChatMessageEvent(
    override val platform: StreamingPlatform,
    override val channelId: String,
    val messageId: String,
    val viewerId: String?,
    val viewerName: String,
    val message: String,
    override val occurredAt: Instant = Instant.now()
) : StreamEvent

data class DonationEvent(
    override val platform: StreamingPlatform,
    override val channelId: String,
    val donationId: String,
    val viewerId: String?,
    val viewerName: String,
    val amount: BigDecimal,
    val currency: String,
    val message: String?,
    override val occurredAt: Instant = Instant.now()
) : StreamEvent

data class MissionDonationEvent(
    override val platform: StreamingPlatform,
    override val channelId: String,
    val donationId: String,
    val viewerId: String?,
    val viewerName: String,
    val amount: BigDecimal,
    val currency: String,
    val mission: String,
    val message: String?,
    override val occurredAt: Instant = Instant.now()
) : StreamEvent
