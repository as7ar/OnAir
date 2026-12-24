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
    private lateinit var messages: MessageCatalog

    fun start(plugin: JavaPlugin, runtime: OnAirRuntime, messages: MessageCatalog) {
        this.plugin = plugin
        this.runtime = runtime
        this.messages = messages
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
        Canvas(UserSettingsScreen(runtime, messages))
            .title(Component.text(messages.text("ui.user.title")))
            .size(360, 300)
            .open(player)
        return true
    }

    fun openAdmin(player: Player): Boolean {
        if (canvasRuntime == null) return false
        Canvas(AdminSettingsScreen(plugin, messages))
            .title(Component.text(messages.text("ui.admin.title")))
            .size(360, 240)
            .open(player)
        return true
    }
}

private class UserSettingsScreen(
    private val runtime: OnAirRuntime,
    private val messages: MessageCatalog
) : Node() {
    override fun getNode(scope: Scope): Node {
        val playerId = scope.viewer().get(Identity.UUID).orElse(null)
            ?: return Text.of(messages.text("ui.error.player"))

        val player = Bukkit.getPlayer(playerId)
            ?: return Text.of(messages.text("ui.error.offline"))

        val preferences = runtime.preferences(playerId)
        val chat = scope.useState(preferences.chatEnabled)
        val donations = scope.useState(preferences.donationEnabled)
        val ownerAudience = messages.text("ui.audience.owner")
        val serverAudience = messages.text("ui.audience.server")
        val audience = scope.useState(
            if (preferences.audience == NotificationAudience.SERVER) serverAudience else ownerAudience
        )
        val leftPosition = messages.text("ui.position.left")
        val centerPosition = messages.text("ui.position.center")
        val rightPosition = messages.text("ui.position.right")
        val hudPosition = scope.useState(
            when (preferences.hudPosition) {
                "CENTER" -> centerPosition
                "RIGHT" -> rightPosition
                else -> leftPosition
            }
        )

        val connections = runtime.connections(playerId)
        val connectionText = connections
            .joinToString("\n") { "${it.platform.koreanName}: ${it.displayName.ifBlank { it.channelId }}" }
            .ifBlank { messages.text("ui.connection.empty") }

        val connectionPanel = Panel.builder()
            .title(messages.text("ui.connection.title"))
            .add(Text.of(connectionText))
            .build()

        val notificationPanel = Panel.builder()
            .title(messages.text("ui.notification.title"))
            .add(SettingRow.builder()
                .label(messages.text("ui.notification.chat"))
                .control(Toggle.of(chat.get()) { enabled ->
                    chat.set(enabled)
                    runtime.updatePreference(playerId, "preferences.chat", enabled)
                })
                .build())
            .add(SettingRow.builder()
                .label(messages.text("ui.notification.donation"))
                .control(Toggle.of(donations.get()) { enabled ->
                    donations.set(enabled)
                    runtime.updatePreference(playerId, "preferences.donations", enabled)
                })
                .build())
            .add(SettingRow.builder()
                .label(messages.text("ui.notification.audience"))
                .control(Segmented.builder<String>()
                    .options(ownerAudience, serverAudience)
                    .value(audience.get()) { value ->
                        audience.set(value)
                        runtime.updatePreference(
                            playerId,
                            "preferences.audience",
                            if (value == serverAudience) NotificationAudience.SERVER.name else NotificationAudience.OWNER.name
                        )
                    }
                    .build())
                .build())
            .build()

        val hudPanel = Panel.builder()
            .title(messages.text("ui.hud.title"))
            .add(SettingRow.builder()
                .label(messages.text("ui.hud.position"))
                .control(Segmented.builder<String>()
                    .options(leftPosition, centerPosition, rightPosition)
                    .value(hudPosition.get()) { value ->
                        hudPosition.set(value)
                        runtime.updateHudPosition(
                            player,
                            when (value) {
                                centerPosition -> "CENTER"
                                rightPosition -> "RIGHT"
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
    private val plugin: JavaPlugin,
    private val messages: MessageCatalog
) : Node() {
    override fun getNode(scope: Scope): Node {
        val playerId = scope.viewer().get(Identity.UUID).orElse(null)
            ?: return Text.of(messages.text("ui.error.player"))
        val player = Bukkit.getPlayer(playerId)
            ?: return Text.of(messages.text("ui.error.offline"))

        val titleEnabled: State<Boolean> = scope.useState(
            plugin.config.getBoolean("후원.타이틀표시", true)
        )

        val donationPanel = Panel.builder()
            .title(messages.text("ui.admin.donation.title"))
            .add(SettingRow.builder()
                .label(messages.text("ui.admin.donation.title-toggle"))
                .control(Toggle.of(titleEnabled.get()) { enabled ->
                    titleEnabled.set(enabled)
                    plugin.config.set("후원.타이틀표시", enabled)
                    plugin.saveConfig()
                })
                .build())
            .build()

        val testPanel = Panel.builder()
            .title(messages.text("ui.admin.test.title"))
            .add(Button.builder()
                .label(messages.text("ui.admin.test.button", "1,000원"))
                .onClick { Bukkit.dispatchCommand(player, "oad 후원테스트 1000") }
                .build())
            .add(Button.builder()
                .label(messages.text("ui.admin.test.button", "5,000원"))
                .onClick { Bukkit.dispatchCommand(player, "oad 후원테스트 5000") }
                .build())
            .add(Button.builder()
                .label(messages.text("ui.admin.test.button", "10,000원"))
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
