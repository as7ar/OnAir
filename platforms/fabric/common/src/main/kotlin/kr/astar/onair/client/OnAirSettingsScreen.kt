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
) : Screen(Component.literal(if (admin) "OnAir 관리자 설정" else "OnAir 설정")) {

    override fun init() {
        val buttonWidth = 220
        val x = (width - buttonWidth) / 2
        var y = 42

        if (admin) {
            addRenderableWidget(Button.builder(titleButtonLabel()) {
                titleEnabled = !titleEnabled
                OnAirClientCommon.sendUiAction(5, if (titleEnabled) 1 else 0)
                OnAirClientCommon.openScreen(OnAirSettingsScreen.admin(titleEnabled))
            }.bounds(x, y, buttonWidth, 20).build())
            y += 26

            listOf(1000, 5000, 10000).forEach { amount ->
                addRenderableWidget(Button.builder(Component.literal("${amount}원 후원 테스트")) {
                    OnAirClientCommon.sendUiAction(6, amount)
                }.bounds(x, y, buttonWidth, 20).build())
                y += 24
            }
        } else {
            addRenderableWidget(Button.builder(toggleLabel("채팅 알림", chatEnabled)) {
                chatEnabled = !chatEnabled
                OnAirClientCommon.sendUiAction(1, if (chatEnabled) 1 else 0)
                OnAirClientCommon.openScreen(user(chatEnabled, donationsEnabled, serverAudience, hudPosition, connections))
            }.bounds(x, y, buttonWidth, 20).build())
            y += 25
            addRenderableWidget(Button.builder(toggleLabel("후원 알림", donationsEnabled)) {
                donationsEnabled = !donationsEnabled
                OnAirClientCommon.sendUiAction(2, if (donationsEnabled) 1 else 0)
                OnAirClientCommon.openScreen(user(chatEnabled, donationsEnabled, serverAudience, hudPosition, connections))
            }.bounds(x, y, buttonWidth, 20).build())
            y += 25
            addRenderableWidget(Button.builder(Component.literal("알림 대상: ${if (serverAudience) "전체" else "스트리머만"}")) {
                serverAudience = !serverAudience
                OnAirClientCommon.sendUiAction(3, if (serverAudience) 1 else 0)
                OnAirClientCommon.openScreen(user(chatEnabled, donationsEnabled, serverAudience, hudPosition, connections))
            }.bounds(x, y, buttonWidth, 20).build())
            y += 25
            addRenderableWidget(Button.builder(Component.literal("HUD 위치: ${listOf("왼쪽", "중앙", "오른쪽")[hudPosition]}")) {
                hudPosition = (hudPosition + 1) % 3
                OnAirClientCommon.sendUiAction(4, hudPosition)
                OnAirClientCommon.openScreen(user(chatEnabled, donationsEnabled, serverAudience, hudPosition, connections))
            }.bounds(x, y, buttonWidth, 20).build())
            y += 34
            addRenderableWidget(Button.builder(Component.literal("닫기")) {
                OnAirClientCommon.openScreen(null)
            }.bounds(x, y, buttonWidth, 20).build())
        }

        if (admin) {
            addRenderableWidget(Button.builder(Component.literal("닫기")) {
                OnAirClientCommon.openScreen(null)
            }.bounds(x, y + 2, buttonWidth, 20).build())
        }
    }

    private fun toggleLabel(name: String, enabled: Boolean) =
        Component.literal("$name: ${if (enabled) "켜짐" else "꺼짐"}")

    private fun titleButtonLabel() =
        Component.literal("후원 타이틀 표시: ${if (titleEnabled) "켜짐" else "꺼짐"}")

    companion object {
        fun user(
            chatEnabled: Boolean,
            donationsEnabled: Boolean,
            serverAudience: Boolean,
            hudPosition: Int,
            connections: List<String>
        ) = OnAirSettingsScreen(
            false, chatEnabled, donationsEnabled, serverAudience, hudPosition, connections, false
        )

        fun admin(titleEnabled: Boolean) = OnAirSettingsScreen(
            true, true, true, false, 0, emptyList(), titleEnabled
        )
    }
}
