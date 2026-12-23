package kr.astar.onair.runtime.skript

import ch.njol.skript.Skript
import ch.njol.skript.lang.Expression
import ch.njol.skript.lang.ExpressionType
import ch.njol.skript.lang.Literal
import ch.njol.skript.lang.SkriptEvent
import ch.njol.skript.lang.SkriptParser
import ch.njol.skript.lang.util.SimpleExpression
import ch.njol.util.Kleenean
import kr.astar.onair.runtime.StreamChatEvent
import kr.astar.onair.runtime.StreamConnectedEvent
import kr.astar.onair.runtime.StreamDisconnectedEvent
import kr.astar.onair.runtime.StreamDonationEvent
import org.bukkit.event.Event

class StreamSkriptChatEvent : SkriptEvent() {
    companion object {
        init { Skript.registerEvent("OnAirChat", StreamSkriptChatEvent::class.java, StreamChatEvent::class.java, "(streaming|stream) chat") }
    }
    override fun init(args: Array<Literal<*>>, matchedPattern: Int, parseResult: SkriptParser.ParseResult) = true
    override fun check(event: Event) = event is StreamChatEvent
    override fun toString(event: Event?, debug: Boolean) = "OnAir streaming chat"
}

class StreamSkriptDonationEvent : SkriptEvent() {
    companion object {
        init { Skript.registerEvent("OnAirDonation", StreamSkriptDonationEvent::class.java, StreamDonationEvent::class.java, "(streaming|stream) donat(e|ion)") }
    }
    override fun init(args: Array<Literal<*>>, matchedPattern: Int, parseResult: SkriptParser.ParseResult) = true
    override fun check(event: Event) = event is StreamDonationEvent
    override fun toString(event: Event?, debug: Boolean) = "OnAir streaming donation"
}

class StreamSkriptConnectedEvent : SkriptEvent() {
    companion object {
        init { Skript.registerEvent("OnAirConnection", StreamSkriptConnectedEvent::class.java, StreamConnectedEvent::class.java, "(streaming|stream) connection") }
    }
    override fun init(args: Array<Literal<*>>, matchedPattern: Int, parseResult: SkriptParser.ParseResult) = true
    override fun check(event: Event) = event is StreamConnectedEvent
    override fun toString(event: Event?, debug: Boolean) = "OnAir connection"
}

class StreamSkriptDisconnectedEvent : SkriptEvent() {
    companion object {
        init { Skript.registerEvent("OnAirDisconnection", StreamSkriptDisconnectedEvent::class.java, StreamDisconnectedEvent::class.java, "(streaming|stream) disconnection") }
    }
    override fun init(args: Array<Literal<*>>, matchedPattern: Int, parseResult: SkriptParser.ParseResult) = true
    override fun check(event: Event) = event is StreamDisconnectedEvent
    override fun toString(event: Event?, debug: Boolean) = "OnAir disconnection"
}

class StreamSkriptExpression : SimpleExpression<String>() {
    companion object {
        init {
            Skript.registerExpression(
                StreamSkriptExpression::class.java,
                String::class.java,
                ExpressionType.PROPERTY,
                "platform [of [(the|a)] (stream[ing]|chat|donat(e|ion)|connection|disconnection)]",
                "[stream[ing]] user['s id]",
                "content [of [the] (stream[ing] chat|donat(e|ion))]",
                "[donat(e|ion)] amount",
                "(channel|stream[ing]) (id|key)",
                "(channel|stream[ing]) display"
            )
        }
    }

    private var pattern = 0

    override fun init(
        expressions: Array<Expression<*>>,
        matchedPattern: Int,
        isDelayed: Kleenean,
        parseResult: SkriptParser.ParseResult
    ): Boolean {
        pattern = matchedPattern
        return true
    }

    override fun get(event: Event): Array<String?> = when (event) {
        is StreamChatEvent -> when (pattern) {
            0 -> arrayOf(event.message.platform.name)
            1 -> arrayOf(event.message.nickname)
            2 -> arrayOf(event.message.content)
            else -> emptyArray()
        }
        is StreamDonationEvent -> when (pattern) {
            0 -> arrayOf(event.donation.platform.name)
            1 -> arrayOf(event.donation.nickname)
            2 -> arrayOf(event.donation.content)
            3 -> arrayOf(event.donation.amount.toString())
            else -> emptyArray()
        }
        is StreamConnectedEvent -> when (pattern) {
            0 -> arrayOf(event.identity.platform.name)
            4 -> arrayOf(event.identity.channelId)
            5 -> arrayOf(event.identity.displayName)
            else -> emptyArray()
        }
        is StreamDisconnectedEvent -> when (pattern) {
            0 -> arrayOf(event.identity.platform.name)
            4 -> arrayOf(event.identity.channelId)
            5 -> arrayOf(event.identity.displayName)
            else -> emptyArray()
        }
        else -> emptyArray()
    }

    override fun isSingle() = true
    override fun getReturnType() = String::class.java
    override fun toString(event: Event?, debug: Boolean) = "OnAir event expression"
}

internal class SkriptBridge(private val plugin: org.bukkit.plugin.java.JavaPlugin) {
    fun register() {
        if (plugin.server.pluginManager.getPlugin("Skript") == null) return

        val classLoader = plugin.javaClass.classLoader
        listOf(
            "kr.astar.onair.runtime.skript.StreamSkriptChatEvent",
            "kr.astar.onair.runtime.skript.StreamSkriptDonationEvent",
            "kr.astar.onair.runtime.skript.StreamSkriptConnectedEvent",
            "kr.astar.onair.runtime.skript.StreamSkriptDisconnectedEvent",
            "kr.astar.onair.runtime.skript.StreamSkriptExpression"
        ).forEach { className ->
            Class.forName(className, true, classLoader)
        }
    }
}
