package kr.astar.onair.client

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import net.minecraft.network.chat.TextColor
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.ArrayDeque

object OnAirClientCommon {
    private data class Entry(val message: Component, val title: Component?, val createdAt: Long)

    private val entries = ArrayDeque<Entry>()
    var screenSetter: ((Screen?) -> Unit)? = null

    fun openScreen(screen: Screen?) {
        screenSetter?.invoke(screen)
    }
    private var enabled = true
    private var maxLines = 5
    private var durationSeconds = 8
    private var backgroundOpacity = 55
    private var backgroundColor = 0x000000
    private var horizontalPosition = 0

    private fun addEntry(message: Component, title: Component?) {
        entries.addLast(Entry(message, title, System.currentTimeMillis()))
        while (entries.size > 100) entries.removeFirst()
    }

    fun initialize() {
        PayloadTypeRegistry.clientboundPlay().register(HudPayload.TYPE, HudPayload.CODEC)
        PayloadTypeRegistry.serverboundPlay().register(HudPayload.TYPE, HudPayload.CODEC)

        ClientPlayConnectionEvents.JOIN.register { _, _, _ ->
            entries.clear()
            ClientPlayNetworking.send(HudPayload(packet(1) {}))
        }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> entries.clear() }

        ClientPlayNetworking.registerGlobalReceiver(HudPayload.TYPE) { payload, _ ->
            runCatching {
                DataInputStream(ByteArrayInputStream(payload.data)).use { input ->
                    when (input.readUnsignedByte()) {
                        5 -> {
                            val chat = input.readBoolean()
                            val donations = input.readBoolean()
                            val serverAudience = input.readBoolean()
                            val position = input.readInt().coerceIn(0, 2)
                            val count = input.readInt().coerceIn(0, 7)
                            val connections = List(count) { "${input.readUTF()}: ${input.readUTF()}" }
                            Minecraft.getInstance().execute {
                                openScreen(OnAirSettingsScreen.user(chat, donations, serverAudience, position, connections))
                            }
                        }
                        6 -> {
                            val titleEnabled = input.readBoolean()
                            Minecraft.getInstance().execute {
                                openScreen(OnAirSettingsScreen.admin(titleEnabled))
                            }
                        }
                        2 -> {
                            enabled = input.readBoolean()
                            maxLines = input.readInt().coerceIn(1, 20)
                            durationSeconds = input.readInt().coerceIn(1, 120)
                            backgroundOpacity = input.readInt().coerceIn(0, 100)
                            backgroundColor = input.readInt() and 0xFFFFFF
                            horizontalPosition = input.readInt().coerceIn(0, 2)
                        }
                        3 -> {
                            val message = parseLegacy(input.readUTF())
                            val titleText = input.readUTF()
                            val title = titleText.takeIf(String::isNotEmpty)?.let(::parseLegacy)
                            addEntry(message, title)
                        }
                        4 -> {
                            val message = parseLegacy(input.readUTF())
                            addEntry(message, null)
                        }
                    }
                }
            }
        }

        ClientTickEvents.END_CLIENT_TICK.register {
            val now = System.currentTimeMillis()
            while (entries.isNotEmpty() && now - entries.first().createdAt >= durationSeconds * 1000L) {
                entries.removeFirst()
            }
        }
    }

    fun sendUiAction(action: Int, value: Int) {
        ClientPlayNetworking.send(HudPayload(packet(7) {
            writeByte(action)
            writeInt(value)
        }))
    }

    fun render(graphics: GuiGraphicsExtractor) {
        if (!enabled || entries.isEmpty()) return
        val font = Minecraft.getInstance().font
        val visible = entries.toList().takeLast(maxLines)
        val maxTextWidth = 260
        val wrapped = visible.map { entry ->
            val titleLines = entry.title?.let { font.split(it, maxTextWidth) }.orEmpty()
            val messageLines = font.split(entry.message, maxTextWidth)
            Triple(entry, titleLines, messageLines)
        }
        val width = wrapped.maxOfOrNull { (_, titleLines, messageLines) ->
            (titleLines + messageLines).maxOfOrNull(font::width) ?: 0
        }?.coerceAtLeast(1) ?: 1
        val screenWidth = Minecraft.getInstance().window.guiScaledWidth
        val x = when (horizontalPosition) {
            1 -> (screenWidth - width - 12) / 2
            2 -> screenWidth - width - 18
            else -> 6
        }.coerceAtLeast(6)

        var y = 6
        wrapped.forEach { (_, titleLines, messageLines) ->
            val lineCount = titleLines.size + messageLines.size
            val height = lineCount * (font.lineHeight + 2) + 8
            if (backgroundOpacity > 0) {
                val alpha = backgroundOpacity * 255 / 100
                graphics.fill(x, y, x + width + 12, y + height, (alpha shl 24) or backgroundColor)
            }

            var lineY = y + 4
            (titleLines + messageLines).forEach { line ->
                graphics.text(font, line, x + 6, lineY, 0xFFFFFFFF.toInt())
                lineY += font.lineHeight + 2
            }
            y += height + 3
        }
    }

    private fun packet(type: Int, write: DataOutputStream.() -> Unit): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeByte(type)
            write(out)
        }
        return bytes.toByteArray()
    }

    private fun parseLegacy(value: String): Component {
        val root = Component.empty()
        var style = Style.EMPTY
        val text = StringBuilder()
        fun flush() {
            if (text.isNotEmpty()) {
                root.append(Component.literal(text.toString()).withStyle(style))
                text.setLength(0)
            }
        }
        var index = 0
        while (index < value.length) {
            if (value[index] == '§' && index + 1 < value.length) {
                flush()
                val code = value[index + 1].lowercaseChar()
                if (code == 'x' && index + 14 <= value.length) {
                    val rgb = value.substring(index + 2, index + 14).filterNot { it == '§' }.toIntOrNull(16)
                    if (rgb != null) {
                        style = Style.EMPTY.withColor(TextColor.fromRgb(rgb))
                        index += 14
                        continue
                    }
                }
                val formatting = ChatFormatting.getByCode(code)
                style = when {
                    formatting == ChatFormatting.RESET -> Style.EMPTY
                    formatting != null && formatting in ChatFormatting.entries.filter {
                        it.ordinal <= ChatFormatting.WHITE.ordinal
                    } -> Style.EMPTY.withColor(formatting)
                    formatting == ChatFormatting.BOLD -> style.withBold(true)
                    formatting == ChatFormatting.ITALIC -> style.withItalic(true)
                    formatting == ChatFormatting.UNDERLINE -> style.withUnderlined(true)
                    formatting == ChatFormatting.STRIKETHROUGH -> style.withStrikethrough(true)
                    formatting == ChatFormatting.OBFUSCATED -> style.withObfuscated(true)
                    else -> style
                }
                index += 2
            } else {
                text.append(value[index])
                index++
            }
        }
        flush()
        return root
    }
}
