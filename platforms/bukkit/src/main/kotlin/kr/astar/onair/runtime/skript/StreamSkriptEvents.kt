package kr.astar.onair.runtime.skript

import ch.njol.skript.lang.Expression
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
import org.bukkit.plugin.java.JavaPlugin
import ch.njol.skript.Skript
import org.skriptlang.skript.bukkit.registration.BukkitSyntaxInfos
import org.skriptlang.skript.registration.DefaultSyntaxInfos
import org.skriptlang.skript.registration.SyntaxRegistry

class StreamSkriptChatEvent : SkriptEvent() {
    override fun init(args: Array<Literal<*>>, matchedPattern: Int, parseResult: SkriptParser.ParseResult) = true
    override fun check(event: Event) = event is StreamChatEvent
    override fun toString(event: Event?, debug: Boolean) = "OnAir streaming chat"
}

class StreamSkriptDonationEvent : SkriptEvent() {
    override fun init(args: Array<Literal<*>>, matchedPattern: Int, parseResult: SkriptParser.ParseResult) = true
    override fun check(event: Event) = event is StreamDonationEvent
    override fun toString(event: Event?, debug: Boolean) = "OnAir streaming donation"
}

class StreamSkriptConnectedEvent : SkriptEvent() {
    override fun init(args: Array<Literal<*>>, matchedPattern: Int, parseResult: SkriptParser.ParseResult) = true
    override fun check(event: Event) = event is StreamConnectedEvent
    override fun toString(event: Event?, debug: Boolean) = "OnAir connection"
}

class StreamSkriptDisconnectedEvent : SkriptEvent() {
    override fun init(args: Array<Literal<*>>, matchedPattern: Int, parseResult: SkriptParser.ParseResult) = true
    override fun check(event: Event) = event is StreamDisconnectedEvent
    override fun toString(event: Event?, debug: Boolean) = "OnAir disconnection"
}

class StreamSkriptExpression : SimpleExpression<String>() {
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
            1 -> event.message.nickname?.let { arrayOf(it) } ?: emptyArray()
            2 -> event.message.content?.let { arrayOf(it) } ?: emptyArray()
            else -> emptyArray()
        }
        is StreamDonationEvent -> when (pattern) {
            0 -> arrayOf(event.donation.platform.name)
            1 -> event.donation.nickname?.let { arrayOf(it) } ?: emptyArray()
            2 -> event.donation.content?.let { arrayOf(it) } ?: emptyArray()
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

internal class SkriptBridge(private val plugin: JavaPlugin) {
    fun register() {
        if (!plugin.server.pluginManager.isPluginEnabled("Skript")) return

        val addon = Skript.instance().registerAddon(plugin.javaClass, plugin.name)
        val registry = addon.syntaxRegistry()

        registry.register(
            BukkitSyntaxInfos.Event.KEY,
            BukkitSyntaxInfos.Event.builder(StreamSkriptChatEvent::class.java, "OnAir Chat")
                .supplier(::StreamSkriptChatEvent)
                .addEvent(StreamChatEvent::class.java)
                .addPattern("(streaming|stream) chat")
                .build()
        )
        registry.register(
            BukkitSyntaxInfos.Event.KEY,
            BukkitSyntaxInfos.Event.builder(StreamSkriptDonationEvent::class.java, "OnAir Donation")
                .supplier(::StreamSkriptDonationEvent)
                .addEvent(StreamDonationEvent::class.java)
                .addPattern("(streaming|stream) donat(e|ion)")
                .build()
        )
        registry.register(
            BukkitSyntaxInfos.Event.KEY,
            BukkitSyntaxInfos.Event.builder(StreamSkriptConnectedEvent::class.java, "OnAir Connection")
                .supplier(::StreamSkriptConnectedEvent)
                .addEvent(StreamConnectedEvent::class.java)
                .addPattern("(streaming|stream) connection")
                .build()
        )
        registry.register(
            BukkitSyntaxInfos.Event.KEY,
            BukkitSyntaxInfos.Event.builder(StreamSkriptDisconnectedEvent::class.java, "OnAir Disconnection")
                .supplier(::StreamSkriptDisconnectedEvent)
                .addEvent(StreamDisconnectedEvent::class.java)
                .addPattern("(streaming|stream) disconnection")
                .build()
        )
        registry.register(
            SyntaxRegistry.EXPRESSION,
            DefaultSyntaxInfos.Expression.builder(StreamSkriptExpression::class.java, String::class.java)
                .supplier(::StreamSkriptExpression)
                .addPatterns(
                    "platform [of [(the|a)] (stream[ing]|chat|donat(e|ion)|connection|disconnection)]",
                    "[stream[ing]] user['s id]",
                    "content [of [the] (stream[ing] chat|donat(e|ion))]",
                    "[donat(e|ion)] amount",
                    "(channel|stream[ing]) (id|key)",
                    "(channel|stream[ing]) display"
                )
                .build()
        )
    }
}
