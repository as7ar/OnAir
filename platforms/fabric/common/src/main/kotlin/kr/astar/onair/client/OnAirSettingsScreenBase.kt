package kr.astar.onair.client

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

abstract class OnAirSettingsScreenBase protected constructor(
    protected val admin: Boolean,
    protected var chatEnabled: Boolean,
    protected var donationsEnabled: Boolean,
    protected var serverAudience: Boolean,
    protected var hudPosition: Int,
    protected val connections: List<String>,
    protected var titleEnabled: Boolean
) : Screen(Component.literal(if (admin) "OnAir 관리자 설정" else "OnAir 설정")) {

    private val panelWidth = 392
    private val settingsCardHeight = 190
    private val panelHeight: Int
        get() = if (admin) 358 else 314 + if (connections.isEmpty()) 0 else 44 + connections.size * 18
    private val uiScale: Float
        get() = minOf(1.35f, (width - 32f) / panelWidth, (height - 32f) / panelHeight).coerceAtLeast(0.1f)
    private val panelX: Int get() = ((width - panelWidth * uiScale) / 2f).toInt()
    private val panelY: Int get() = ((height - panelHeight * uiScale) / 2f).toInt()

    override fun init() {
        val x = 0
        val y = 0

        if (admin) {
            val cardY = y + 68
            addHitbox(x + 14, cardY + 36, panelWidth - 28, 34) {
                titleEnabled = !titleEnabled
                OnAirClientCommon.sendUiAction(5, if (titleEnabled) 1 else 0)
                OnAirClientCommon.openScreen(OnAirSettingsScreen.admin(titleEnabled))
            }
            val testsY = cardY + 94
            listOf(1000, 5000, 10000).forEachIndexed { index, amount ->
                addHitbox(x + 14, testsY + 30 + index * 30, panelWidth - 28, 26) {
                    OnAirClientCommon.sendUiAction(6, amount)
                }
            }
        } else {
            val cardY = y + 68
            repeat(4) { index ->
                addHitbox(x + 14, cardY + 34 + index * 36, panelWidth - 28, 34) {
                    when (index) {
                        0 -> {
                            chatEnabled = !chatEnabled
                            OnAirClientCommon.sendUiAction(1, if (chatEnabled) 1 else 0)
                        }
                        1 -> {
                            donationsEnabled = !donationsEnabled
                            OnAirClientCommon.sendUiAction(2, if (donationsEnabled) 1 else 0)
                        }
                        2 -> {
                            serverAudience = !serverAudience
                            OnAirClientCommon.sendUiAction(3, if (serverAudience) 1 else 0)
                        }
                        3 -> {
                            hudPosition = (hudPosition + 1) % 3
                            OnAirClientCommon.sendUiAction(4, hudPosition)
                        }
                    }
                    OnAirClientCommon.openScreen(
                        OnAirSettingsScreen.user(chatEnabled, donationsEnabled, serverAudience, hudPosition, connections)
                    )
                }
            }
        }

        addHitbox(x + 14, y + panelHeight - 46, panelWidth - 28, 32) {
            OnAirClientCommon.openScreen(null)
        }
    }

    private fun addHitbox(x: Int, y: Int, width: Int, height: Int, action: () -> Unit) {
        val button = Button.builder(Component.empty()) { action() }
            .bounds(
                panelX + (x * uiScale).toInt(),
                panelY + (y * uiScale).toInt(),
                (width * uiScale).toInt().coerceAtLeast(1),
                (height * uiScale).toInt().coerceAtLeast(1)
            )
            .build()
        button.alpha = 0f
        addRenderableWidget(button)
    }

    protected fun renderCanvas(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val mouseLocalX = (mouseX - panelX) / uiScale
        val mouseLocalY = (mouseY - panelY) / uiScale
        val x = 0
        val y = 0
        val bottom = panelHeight

        graphics.fill(0, 0, width, height, 0x33060606)
        graphics.pose().pushMatrix()
        graphics.pose().translate(panelX.toFloat(), panelY.toFloat())
        graphics.pose().scale(uiScale, uiScale)
        graphics.fill(x - 2, y - 2, x + panelWidth + 2, bottom + 2, 0xFF111112.toInt())
        graphics.fill(x - 1, y - 1, x + panelWidth + 1, bottom + 1, 0xFF1E1E1F.toInt())
        graphics.fill(x, y, x + panelWidth, bottom, 0xFF313233.toInt())

        graphics.fill(x, y, x + panelWidth, y + 54, 0xFF3C3D3E.toInt())
        graphics.fill(x, y + 53, x + panelWidth, y + 55, 0xFF3B8327.toInt())
        graphics.fill(x + 16, y + 15, x + 19, y + 38, 0xFF45BDEB.toInt())
        text(graphics, "OnAir", x + 29, y + 13, 0xFFFFFFFF.toInt())
        text(graphics, if (admin) "ADMINISTRATION" else "CLIENT SETTINGS", x + 29, y + 29, 0xFFB1B2B5.toInt())
        text(graphics, "✕", x + panelWidth - 24, y + 20, 0xFFFCFCFC.toInt())

        if (admin) renderAdmin(graphics, x, y, mouseLocalX.toInt(), mouseLocalY.toInt())
        else renderUser(graphics, x, y, mouseLocalX.toInt(), mouseLocalY.toInt())

        drawButton(graphics, x + 14, bottom - 46, panelWidth - 28, 32, "닫기", mouseLocalX.toInt(), mouseLocalY.toInt(), true)
        graphics.pose().popMatrix()
    }

    private fun renderUser(graphics: GuiGraphicsExtractor, x: Int, y: Int, mouseX: Int, mouseY: Int) {
        val cardY = y + 68
        drawCard(graphics, x + 12, cardY, panelWidth - 24, settingsCardHeight)
        text(graphics, "알림 설정", x + 26, cardY + 10, 0xFFFCFCFC.toInt())
        text(graphics, "HUD 표시와 알림 동작을 관리해.", x + 26, cardY + 22, 0xFFB1B2B5.toInt())

        val labels = listOf(
            "채팅 알림" to "새 채팅 메시지를 HUD에 표시",
            "후원 알림" to "새 후원 이벤트를 HUD에 표시",
            "알림 대상" to "알림을 표시할 플레이어 범위",
            "HUD 위치" to "화면에 표시할 정렬 위치"
        )
        labels.forEachIndexed { index, (label, description) ->
            val rowY = cardY + 34 + index * 36
            val hovered = inside(mouseX, mouseY, x + 14, rowY, panelWidth - 28, 34)
            graphics.fill(x + 16, rowY, x + panelWidth - 16, rowY + 34,
                if (hovered) 0xFF48494A.toInt() else 0xFF313233.toInt())
            text(graphics, label, x + 25, rowY + 5, 0xFFFCFCFC.toInt())
            text(graphics, description, x + 25, rowY + 18, 0xFFB1B2B5.toInt())
            when (index) {
                0 -> drawToggle(graphics, x + panelWidth - 65, rowY + 9, chatEnabled)
                1 -> drawToggle(graphics, x + panelWidth - 65, rowY + 9, donationsEnabled)
                2 -> drawValue(graphics, x + panelWidth - 112, rowY + 7, if (serverAudience) "전체" else "스트리머만")
                3 -> drawValue(graphics, x + panelWidth - 112, rowY + 7, listOf("왼쪽", "중앙", "오른쪽")[hudPosition.coerceIn(0, 2)])
            }
        }

        if (connections.isNotEmpty()) {
            val connectionY = cardY + settingsCardHeight + 10
            val cardHeight = 34 + connections.size * 18
            drawCard(graphics, x + 12, connectionY, panelWidth - 24, cardHeight)
            text(graphics, "연결된 플랫폼", x + 26, connectionY + 10, 0xFFECF4FC.toInt())
            connections.forEachIndexed { index, connection ->
                val rowY = connectionY + 29 + index * 18
                graphics.fill(x + 26, rowY + 3, x + 32, rowY + 9, 0xFF629B51.toInt())
                text(graphics, connection, x + 40, rowY, 0xFFB1B2B5.toInt())
            }
        }
    }

    private fun renderAdmin(graphics: GuiGraphicsExtractor, x: Int, y: Int, mouseX: Int, mouseY: Int) {
        val cardY = y + 68
        drawCard(graphics, x + 12, cardY, panelWidth - 24, 84)
        text(graphics, "관리자 설정", x + 26, cardY + 10, 0xFFECF4FC.toInt())
        text(graphics, "후원 타이틀 표시 여부", x + 26, cardY + 43, 0xFFE7F0FA.toInt())
        drawToggle(graphics, x + panelWidth - 65, cardY + 42, titleEnabled)

        val testsY = cardY + 94
        drawCard(graphics, x + 12, testsY, panelWidth - 24, 140)
        text(graphics, "테스트 후원", x + 26, testsY + 10, 0xFFECF4FC.toInt())
        listOf(1000, 5000, 10000).forEachIndexed { index, amount ->
            drawButton(graphics, x + 24, testsY + 30 + index * 30, panelWidth - 48, 26,
                "${amount}원 후원 보내기", mouseX, mouseY, false)
        }
    }

    private fun drawCard(graphics: GuiGraphicsExtractor, x: Int, y: Int, width: Int, height: Int) {
        graphics.fill(x, y, x + width, y + height, 0xFF242526.toInt())
        graphics.fill(x, y, x + width, y + 1, 0xFF1E1E1F.toInt())
        graphics.fill(x, y + height - 1, x + width, y + height, 0xFF35465D.toInt())
        graphics.fill(x, y, x + 1, y + height, 0xFF35465D.toInt())
        graphics.fill(x + width - 1, y, x + width, y + height, 0xFF35465D.toInt())
    }

    private fun drawToggle(graphics: GuiGraphicsExtractor, x: Int, y: Int, enabled: Boolean) {
        val track = if (enabled) 0xFF3B8327.toInt() else 0xFF3A3B3C.toInt()
        graphics.fill(x, y, x + 34, y + 16, track)
        graphics.fill(if (enabled) x + 19 else x + 3, y + 3, if (enabled) x + 31 else x + 15, y + 13, 0xFFFCFCFC.toInt())
    }

    private fun drawValue(graphics: GuiGraphicsExtractor, x: Int, y: Int, value: String) {
        val valueWidth = font.width(value) + 16
        graphics.fill(x, y, x + valueWidth, y + 20, 0xFF1D4C13.toInt())
        text(graphics, value, x + 8, y + 6, 0xFFFCFCFC.toInt())
    }

    private fun drawButton(graphics: GuiGraphicsExtractor, x: Int, y: Int, width: Int, height: Int,
                           label: String, mouseX: Int, mouseY: Int, primary: Boolean) {
        val hovered = inside(mouseX, mouseY, x, y, width, height)
        val color = when {
            primary && hovered -> 0xFF629B51.toInt()
            primary -> 0xFF3B8327.toInt()
            hovered -> 0xFF48494A.toInt()
            else -> 0xFF313233.toInt()
        }
        graphics.fill(x, y, x + width, y + height, color)
        graphics.fill(x, y, x + width, y + 1, 0xFF6D6E70.toInt())
        graphics.centeredText(font, Component.literal(label), x + width / 2, y + (height - font.lineHeight) / 2, 0xFFFFFFFF.toInt())
    }

    private fun text(graphics: GuiGraphicsExtractor, value: String, x: Int, y: Int, color: Int) {
        graphics.text(font, Component.literal(value), x, y, color)
    }

    private fun inside(mouseX: Int, mouseY: Int, x: Int, y: Int, width: Int, height: Int) =
        mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height
}
