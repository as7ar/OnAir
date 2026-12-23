package kr.astar.onair.core.events

import kr.astar.onair.enums.Platforms
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

sealed interface StreamEvent {
    val platform: Platforms
    val channelId: String
    val occurredAt: Instant
}

data class ChatMessageEvent(
    override val platform: Platforms,
    override val channelId: String,
    val messageId: String,
    val viewerId: String?,
    val viewerName: String,
    val message: String,
    override val occurredAt: Instant = Instant.now()
) : StreamEvent

data class DonationEvent(
    override val platform: Platforms,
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
    override val platform: Platforms,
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
