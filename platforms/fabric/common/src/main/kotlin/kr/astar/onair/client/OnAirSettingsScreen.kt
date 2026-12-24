package kr.astar.onair.client

import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

class OnAirSettingsScreen private constructor(
    private val admin: Boolean,
    private var chatEnabled: Boolean,
    private var donationsEnabled: Boolean,
    private var serverAudience: Boolean,
    private var hudPosition: Int,
    private val connections: List<String>,
    private var titleEnabled: Boolean
) : Screen(Component.literal(if (admin) "OnAir 관리자" else "OnAir 설정")) {

    override fun init() {
        clearWidgets()
        val buttonWidth = 280
        val buttonHeight = 24
        val gap = 7
        val x = (width - buttonWidth) / 2
        var y = if (admin) 54 else 48

        fun addRow(label: Component, action: (() -> Unit)? = null) {
            val button = Button.builder(label) { action?.invoke() }
                .bounds(x, y, buttonWidth, buttonHeight).build()
            if (action == null) button.active = false
            addRenderableWidget(button)
            y += buttonHeight + gap
        }

        if (admin) {
            addRow(Component.literal("관리자 도구"))
            addRow(toggleLabel("후원 타이틀", titleEnabled)) {
                titleEnabled = !titleEnabled
                OnAirClientCommon.sendUiAction(5, if (titleEnabled) 1 else 0)
                OnAirClientCommon.openScreen(admin(titleEnabled))
            }
            y += 8
            addRow(Component.literal("테스트 후원"))
            listOf(1000, 5000, 10000).forEach { amount ->
                addRow(Component.literal("${amount}원 후원 보내기")) {
                    OnAirClientCommon.sendUiAction(6, amount)
                }
            }
        } else {
            addRow(Component.literal("개인 설정"))
            addRow(toggleLabel("채팅 알림", chatEnabled)) {
                chatEnabled = !chatEnabled
                OnAirClientCommon.sendUiAction(1, if (chatEnabled) 1 else 0)
                refreshUserScreen()
            }
            addRow(toggleLabel("후원 알림", donationsEnabled)) {
                donationsEnabled = !donationsEnabled
                OnAirClientCommon.sendUiAction(2, if (donationsEnabled) 1 else 0)
                refreshUserScreen()
            }
            addRow(Component.literal("알림 대상  ·  ${if (serverAudience) "전체" else "스트리머만"}")) {
                serverAudience = !serverAudience
                OnAirClientCommon.sendUiAction(3, if (serverAudience) 1 else 0)
                refreshUserScreen()
            }
            addRow(Component.literal("HUD 위치  ·  ${listOf("왼쪽", "중앙", "오른쪽")[hudPosition]}")) {
                hudPosition = (hudPosition + 1) % 3
                OnAirClientCommon.sendUiAction(4, hudPosition)
                refreshUserScreen()
            }
            if (connections.isNotEmpty()) {
                y += 8
                addRow(Component.literal("연결된 플랫폼"))
                connections.forEach { connection -> addRow(Component.literal("●  $connection")) }
            }
        }

        y += 8
        addRow(Component.literal("닫기")) { OnAirClientCommon.openScreen(null) }
    }

    private fun refreshUserScreen() {
        OnAirClientCommon.openScreen(user(chatEnabled, donationsEnabled, serverAudience, hudPosition, connections))
    }

    private fun toggleLabel(name: String, enabled: Boolean) =
        Component.literal("${if (enabled) "●" else "○"}  $name  ·  ${if (enabled) "켜짐" else "꺼짐"}")

    companion object {
        fun user(chatEnabled: Boolean, donationsEnabled: Boolean, serverAudience: Boolean, hudPosition: Int, connections: List<String>) =
            OnAirSettingsScreen(false, chatEnabled, donationsEnabled, serverAudience, hudPosition, connections, false)

        fun admin(titleEnabled: Boolean) = OnAirSettingsScreen(true, true, true, false, 0, emptyList(), titleEnabled)
    }
}
