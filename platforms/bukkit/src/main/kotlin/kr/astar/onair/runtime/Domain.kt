package kr.astar.onair.runtime

import org.bukkit.entity.Player
import org.bukkit.event.HandlerList
import org.bukkit.event.player.PlayerEvent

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
