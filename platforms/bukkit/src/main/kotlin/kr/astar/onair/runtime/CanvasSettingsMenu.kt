package kr.astar.onair.runtime

import me.chubbyduck.canvas.Canvas
import me.chubbyduck.canvas.elements.control.Button
import me.chubbyduck.canvas.elements.control.Segmented
import me.chubbyduck.canvas.elements.control.Toggle
import me.chubbyduck.canvas.elements.display.Panel
import me.chubbyduck.canvas.elements.display.SettingRow
import me.chubbyduck.canvas.elements.display.Text
import me.chubbyduck.canvas.elements.layout.Column
import me.chubbyduck.canvas.layout.Align
import me.chubbyduck.canvas.node.Node
import me.chubbyduck.canvas.paper.CanvasRuntime
import me.chubbyduck.canvas.state.Scope
import me.chubbyduck.canvas.state.State
import net.kyori.adventure.identity.Identity
import net.kyori.adventure.text.Component
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.plugin.java.JavaPlugin

internal object CanvasSettingsMenu {
    private var canvasRuntime: CanvasRuntime? = null
    private lateinit var runtime: OnAirRuntime
    private lateinit var plugin: JavaPlugin

    fun start(plugin: JavaPlugin, runtime: OnAirRuntime) {
        this.plugin = plugin
        this.runtime = runtime
        canvasRuntime = CanvasRuntime.bootstrap(plugin)
            .register(UserSettingsScreen::class.java, AdminSettingsScreen::class.java)
            .start()
    }

    fun stop() {
        canvasRuntime?.stop()
        canvasRuntime = null
    }

    fun openUser(player: Player): Boolean {
        if (canvasRuntime == null) return false
        Canvas(UserSettingsScreen(runtime))
            .title(Component.text("OnAir 설정"))
            .size(360, 300)
            .open(player)
        return true
    }

    fun openAdmin(player: Player): Boolean {
        if (canvasRuntime == null) return false
        Canvas(AdminSettingsScreen(plugin))
            .title(Component.text("OnAir 관리자 설정"))
            .size(360, 240)
            .open(player)
        return true
    }
}

private class UserSettingsScreen(
    private val runtime: OnAirRuntime
) : Node() {
    override fun getNode(scope: Scope): Node {
        val playerId = scope.viewer().get(Identity.UUID).orElse(null)
            ?: return Text.of("플레이어 정보를 불러올 수 없습니다.")

        val player = Bukkit.getPlayer(playerId)
            ?: return Text.of("플레이어가 접속 중이 아닙니다.")

        val preferences = runtime.preferences(playerId)
        val chat = scope.useState(preferences.chatEnabled)
        val donations = scope.useState(preferences.donationEnabled)
        val audience = scope.useState(
            if (preferences.audience == NotificationAudience.SERVER) "전체" else "스트리머만"
        )
        val hudPosition = scope.useState(
            when (preferences.hudPosition) {
                "CENTER" -> "중앙"
                "RIGHT" -> "오른쪽"
                else -> "왼쪽"
            }
        )

        val connections = runtime.connections(playerId)
        val connectionText = connections
            .joinToString("\n") { "${it.platform.koreanName}: ${it.displayName.ifBlank { it.channelId }}" }
            .ifBlank { "연결된 플랫폼이 없습니다." }

        val connectionPanel = Panel.builder()
            .title("플랫폼 연결")
            .add(Text.of(connectionText))
            .build()

        val notificationPanel = Panel.builder()
            .title("알림 설정")
            .add(SettingRow.builder()
                .label("채팅 알림")
                .control(Toggle.of(chat.get()) { enabled ->
                    chat.set(enabled)
                    runtime.updatePreference(playerId, "preferences.chat", enabled)
                })
                .build())
            .add(SettingRow.builder()
                .label("후원 알림")
                .control(Toggle.of(donations.get()) { enabled ->
                    donations.set(enabled)
                    runtime.updatePreference(playerId, "preferences.donations", enabled)
                })
                .build())
            .add(SettingRow.builder()
                .label("알림 대상")
                .control(Segmented.builder<String>()
                    .options("스트리머만", "전체")
                    .value(audience.get()) { value ->
                        audience.set(value)
                        runtime.updatePreference(
                            playerId,
                            "preferences.audience",
                            if (value == "전체") NotificationAudience.SERVER.name else NotificationAudience.OWNER.name
                        )
                    }
                    .build())
                .build())
            .build()

        val hudPanel = Panel.builder()
            .title("클라이언트 HUD")
            .add(SettingRow.builder()
                .label("HUD 위치")
                .control(Segmented.builder<String>()
                    .options("왼쪽", "중앙", "오른쪽")
                    .value(hudPosition.get()) { value ->
                        hudPosition.set(value)
                        runtime.updateHudPosition(
                            player,
                            when (value) {
                                "중앙" -> "CENTER"
                                "오른쪽" -> "RIGHT"
                                else -> "LEFT"
                            }
                        )
                    }
                    .build())
                .build())
            .build()

        return Column.builder()
            .gap(5)
            .align(Align.STRETCH)
            .add(connectionPanel)
            .add(notificationPanel)
            .add(hudPanel)
            .build()
    }
}

private class AdminSettingsScreen(
    private val plugin: JavaPlugin
) : Node() {
    override fun getNode(scope: Scope): Node {
        val playerId = scope.viewer().get(Identity.UUID).orElse(null)
            ?: return Text.of("플레이어 정보를 불러올 수 없습니다.")
        val player = Bukkit.getPlayer(playerId)
            ?: return Text.of("플레이어가 접속 중이 아닙니다.")

        val titleEnabled: State<Boolean> = scope.useState(
            plugin.config.getBoolean("후원.타이틀표시", true)
        )

        val donationPanel = Panel.builder()
            .title("후원 설정")
            .add(SettingRow.builder()
                .label("후원 타이틀 표시")
                .control(Toggle.of(titleEnabled.get()) { enabled ->
                    titleEnabled.set(enabled)
                    plugin.config.set("후원.타이틀표시", enabled)
                    plugin.saveConfig()
                })
                .build())
            .build()

        val testPanel = Panel.builder()
            .title("후원 테스트")
            .add(Button.builder()
                .label("1,000원 테스트")
                .onClick { Bukkit.dispatchCommand(player, "oad 후원테스트 1000") }
                .build())
            .add(Button.builder()
                .label("5,000원 테스트")
                .onClick { Bukkit.dispatchCommand(player, "oad 후원테스트 5000") }
                .build())
            .add(Button.builder()
                .label("10,000원 테스트")
                .onClick { Bukkit.dispatchCommand(player, "oad 후원테스트 10000") }
                .build())
            .build()

        return Column.builder()
            .gap(5)
            .align(Align.STRETCH)
            .add(donationPanel)
            .add(testPanel)
            .build()
    }
}
