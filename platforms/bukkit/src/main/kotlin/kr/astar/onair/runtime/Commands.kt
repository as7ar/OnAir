package kr.astar.onair.runtime

import org.bukkit.Bukkit
import org.bukkit.command.CommandMap
import org.bukkit.command.CommandSender
import net.kyori.adventure.text.Component
import net.kyori.adventure.title.Title
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.audience.Audience
import org.bukkit.command.defaults.BukkitCommand
import org.bukkit.entity.Player
import org.bukkit.plugin.java.JavaPlugin
import java.io.File

internal class RuntimeCommandRegistry(
    private val plugin: JavaPlugin,
    private val messages: MessageCatalog,
    private val settings: RuntimeSettings,
    private val runtime: OnAirRuntime,
    private val players: PlayerRepository
) {
    private val registered = mutableListOf<BukkitCommand>()
    private val commandMap: CommandMap by lazy {
        runCatching {
            plugin.server.javaClass.getMethod("getCommandMap").invoke(plugin.server) as CommandMap
        }.getOrElse {
            plugin.server.javaClass.getDeclaredField("commandMap").apply { isAccessible = true }
                .get(plugin.server) as CommandMap
        }
    }

    fun register() {
        val config = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(File(plugin.dataFolder, "command.yml"))
        val userName = config.getString("command.oa.name", "oa") ?: "oa"
        val adminName = config.getString("command.oadmin.name", "oadmin") ?: "oadmin"
        registered += UserCommand(
            userName,
            config.getStringList("command.oa.aliases"),
            config.getString("command.oa.description", "OnAir 명령어") ?: "OnAir 명령어",
            messages, settings, runtime, players
        )
        registered += AdminCommand(
            adminName,
            config.getStringList("command.oadmin.aliases"),
            config.getString("command.oadmin.description", "OnAir 관리자 명령어") ?: "OnAir 관리자 명령어",
            plugin, messages, settings, runtime, players
        )
        registered.forEach { commandMap.register(plugin.name.lowercase(), it) }
    }

    fun close() {
        registered.asReversed().forEach { it.unregister(commandMap) }
        registered.clear()
    }
}

private class UserCommand(
    name: String,
    aliases: List<String>,
    description: String,
    private val messages: MessageCatalog,
    private val settings: RuntimeSettings,
    private val runtime: OnAirRuntime,
    private val players: PlayerRepository
) : BukkitCommand(name, description, "/$name", aliases) {
    private val commandName = name

    override fun execute(sender: CommandSender, label: String, args: Array<out String>): Boolean {
        val player = sender as? Player ?: run {
            sender.sendMessage("이 명령어는 플레이어만 사용할 수 있습니다.")
            return true
        }
        if (!player.hasPermission("astar.oa.channel")) {
            messages.send(sender, "command.oa.permission.no")
            return true
        }

        when (args.firstOrNull()) {
            "등록" -> {
                val platform = args.getOrNull(1)?.let(StreamingPlatform::parse)
                val id = args.getOrNull(2)
                if (args.size != 3 || platform == null || id.isNullOrBlank()) {
                    help(sender, "command.oa.help")
                    return true
                }
                runCatching { runtime.connect(player, platform, id) }
                    .onFailure { runtime.reportConnectionFailure(player.uniqueId, it) }
                    .onSuccess { future -> future.whenComplete { _, error ->
                        if (error != null) runtime.reportConnectionFailure(player.uniqueId, error)
                    } }
            }
            "등록해제" -> {
                val platform = args.getOrNull(1)?.let(StreamingPlatform::parse)
                if (platform == null) help(sender, "command.oa.help")
                else if (!runtime.disconnect(player.uniqueId, platform)) messages.send(sender, "alert.not.connection")
                else messages.sendRaw(sender, "<green>${settings.platformName(platform)} 연결을 해제했습니다.</green>")
            }
            "정보" -> {
                StreamingPlatform.entries.forEach { platform ->
                    val identity = runtime.identity(player.uniqueId, platform)
                    val state = if (identity == null) "<red>미연결</red>" else "<green>${identity.displayName}</green> <gray>(${identity.channelId})</gray>"
                    val received = runtime.lastReceived(player.uniqueId, platform)?.let {
                        java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                            .withZone(java.time.ZoneId.systemDefault()).format(it)
                    } ?: "없음"
                    messages.sendRaw(sender, "<gray>${settings.platformName(platform)}: $state <dark_gray>|</dark_gray> 마지막 수신: $received</gray>")
                }
            }
            "설정" -> updateSetting(player, args)
            "도움말" -> help(sender, "command.oa.help")
            null -> if (!runtime.openUserSettings(player)) help(sender, "command.oa.help")
            else -> help(sender, "command.oa.help")
        }
        return true
    }

    private fun updateSetting(player: Player, args: Array<out String>) {
        val key = args.getOrNull(1)
        val value = args.getOrNull(2)
        if (key == null || value == null) {
            help(player, "command.oa.help")
            return
        }
        when (key) {
            "채팅알림" -> {
                if (value !in setOf("켜기", "끄기")) {
                    help(player, "command.oa.help")
                    return
                }
                val enabled = value == "켜기"
                runtime.updatePreference(player.uniqueId, "preferences.chat", enabled)
                messages.sendRaw(player, if (enabled) "<green>채팅 알림을 켰습니다.</green>" else "<yellow>채팅 알림을 껐습니다.</yellow>")
            }
            "후원알림" -> {
                if (value !in setOf("켜기", "끄기")) {
                    help(player, "command.oa.help")
                    return
                }
                val enabled = value == "켜기"
                runtime.updatePreference(player.uniqueId, "preferences.donations", enabled)
                messages.sendRaw(player, if (enabled) "<green>후원 알림을 켰습니다.</green>" else "<yellow>후원 알림을 껐습니다.</yellow>")
            }
            "HUD위치" -> {
                val position = when (value) {
                    "좌", "왼쪽", "left" -> "LEFT"
                    "중", "중앙", "center" -> "CENTER"
                    "우", "오른쪽", "right" -> "RIGHT"
                    else -> null
                }
                if (position == null) {
                    messages.sendRaw(player, "<red>HUD 위치는 좌, 중, 우 중 하나로 입력해야 합니다.</red>")
                    return
                }
                runtime.updateHudPosition(player, position)
                messages.sendRaw(player, "<green>클라이언트 HUD 위치를 ${when (position) { "LEFT" -> "왼쪽"; "CENTER" -> "중앙"; else -> "오른쪽" }}으로 변경했습니다.</green>")
            }
            "메세지대상" -> {
                if (value !in setOf("전체", "스트리머만")) {
                    help(player, "command.oa.help")
                    return
                }
                val audience = if (value == "전체") NotificationAudience.SERVER else NotificationAudience.OWNER
                runtime.updatePreference(player.uniqueId, "preferences.audience", audience.name)
                messages.sendRaw(player, "<green>알림 대상을 ${if (audience == NotificationAudience.SERVER) "전체" else "스트리머만"}으로 변경했습니다.</green>")
            }
            "채널이름" -> {
                val platform = args.getOrNull(2)?.let(StreamingPlatform::parse)
                val display = args.drop(3).joinToString(" ")
                if (platform == null || display.isNullOrBlank()) {
                    messages.sendRaw(player, "<red>사용법: /$commandName 설정 채널이름 <플랫폼> <이름></red>")
                    return
                }
                val identity = runtime.identity(player.uniqueId, platform)
                if (identity == null) messages.send(sender = player, key = "alert.not.connection")
                else {
                    players.putConnection(player.uniqueId, identity.copy(displayName = display))
                    messages.sendRaw(player, "<green>채널 표시 이름을 변경했습니다.</green>")
                }
            }
            else -> help(player, "command.oa.help")
        }
    }

    private fun help(sender: CommandSender, key: String) {
        messages.sendList(sender, key, mapOf("command" to commandName))
    }

    override fun tabComplete(sender: CommandSender, alias: String, args: Array<out String>): List<String> {
        val platforms = StreamingPlatform.entries.map(StreamingPlatform::koreanName)
        val choices = when (args.size) {
            1 -> listOf("등록", "등록해제", "정보", "설정", "도움말")
            2 -> when (args[0]) {
                "등록", "등록해제" -> platforms
                "설정" -> listOf("채팅알림", "후원알림", "메세지대상", "채널이름", "HUD위치")
                else -> emptyList()
            }
            3 -> when (args[0]) {
                "설정" -> when (args[1]) {
                    "채팅알림", "후원알림" -> listOf("켜기", "끄기")
                    "메세지대상" -> listOf("스트리머만", "전체")
                    "HUD위치" -> listOf("좌", "중", "우")
                    "채널이름" -> platforms
                    else -> emptyList()
                }
                else -> emptyList()
            }
            4 -> emptyList()
            else -> emptyList()
        }
        return choices.filter { it.startsWith(args.lastOrNull().orEmpty(), true) }
    }
}

private class AdminCommand(
    name: String,
    aliases: List<String>,
    description: String,
    private val plugin: JavaPlugin,
    private val messages: MessageCatalog,
    private val settings: RuntimeSettings,
    private val runtime: OnAirRuntime,
    private val players: PlayerRepository
) : BukkitCommand(name, description, "/$name", aliases) {
    private val commandName = name

    override fun execute(sender: CommandSender, label: String, args: Array<out String>): Boolean {
        if (!sender.hasPermission("astar.oa.admin")) {
            messages.send(sender, "command.oa.permission.no")
            return true
        }
        when (args.firstOrNull()) {
            "후원" -> {
                val amount = args.getOrNull(1)?.toIntOrNull()
                val command = args.drop(2).joinToString(" ")
                if (amount == null || amount <= 0 || command.isBlank()) {
                    sender.sendMessage("사용법: /$label 후원 <금액> <명령어>")
                    return true
                }
                plugin.config.set("후원이벤트.$amount", command)
                plugin.saveConfig()
                messages.sendRaw(sender, "<green>${amount}원 후원 명령어를 저장했습니다.</green>")
            }
            "도움말" -> messages.sendList(sender, "command.oadmin.help", mapOf("command" to label))
            null -> {
                val player = sender as? Player
                if (player == null || !runtime.openAdminSettings(player)) {
                    messages.sendList(sender, "command.oadmin.help", mapOf("command" to label))
                }
            }
            "후원테스트" -> {
                val amount = args.getOrNull(1)?.toDoubleOrNull()
                val targetName = args.getOrNull(2)
                val target = if (targetName == null) sender as? Player else Bukkit.getPlayerExact(targetName)
                if (amount == null || !amount.isFinite() || amount <= 0.0) {
                    sender.sendMessage("후원 금액은 0보다 큰 숫자로 입력해야 합니다.")
                    return true
                }
                if (target == null) {
                    sender.sendMessage(if (targetName == null) "플레이어를 지정해야 합니다." else "해당 플레이어를 찾을 수 없습니다.")
                    return true
                }
                val replacements = mapOf(
                    "{player}" to target.name,
                    "{user}" to "(익명)",
                    "{nick}" to "(익명)",
                    "{msg}" to "test",
                    "{paid}" to amount.toString(),
                    "{plat}" to "TEST",
                    "{ch}" to "UNKNOWN"
                )
                fun render(template: String) = replacements.entries.fold(template) { value, entry -> value.replace(entry.key, entry.value) }
                if (plugin.config.getBoolean("후원.타이틀표시", true)) {
                    val title = formatMessage(
                        plugin.config.getString("후원.타이틀형식") ?: "<yellow>{paid}</yellow><white>원 후원!</white>",
                        settings, StreamingPlatform.CHZZK, "UNKNOWN", "(익명)", "test", amount, "TEST"
                    )
                    target.showTitle(Title.title(Component.empty(), title))
                }
                val message = formatMessage(
                    plugin.config.getString("후원.형식") ?: "<yellow>{paid}원</yellow> 테스트 후원",
                    settings, StreamingPlatform.CHZZK, "UNKNOWN", "(익명)", "test", amount, "TEST"
                )
                target.sendMessage(message)
                val configured = plugin.config.getString("후원이벤트.${amount.toInt()}")
                if (!configured.isNullOrBlank() && configured != "(console:)명령어") {
                    val command = render(configured)
                    if (command.startsWith("console:", true)) Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command.substringAfter(':').trimStart())
                    else {
                        val wasOp = target.isOp
                        try { target.isOp = true; target.performCommand(command) } finally { target.isOp = wasOp }
                    }
                }
            }
            "플러그인초기화" -> {
                val player = sender as? Player ?: run {
                    sender.sendMessage("초기화는 플레이어만 확인할 수 있습니다.")
                    return true
                }
                val confirmation = Component.text(" [초기화]")
                    .clickEvent(ClickEvent.callback { _: Audience ->
                        runtime.stop()
                        plugin.dataFolder.deleteRecursively()
                        Bukkit.getPluginManager().disablePlugin(plugin)
                    })
                player.sendMessage(Component.text("OnAir 데이터를 초기화하고 플러그인을 비활성화하시겠습니까?").append(confirmation))
            }
            else -> modifyPlayer(sender, args)
        }
        return true
    }

    private fun modifyPlayer(sender: CommandSender, args: Array<out String>) {
        val target = args.firstOrNull()?.let(Bukkit::getPlayerExact) ?: run {
            sender.sendMessage("사용법: /$commandName <플레이어> <설정> <값>")
            return
        }
        val setting = args.getOrNull(1)
        val value = args.getOrNull(2)
        if (setting == null || value == null) {
            sender.sendMessage("사용법: /$commandName <플레이어> <채팅알림|후원알림|메세지대상|채널이름> <값>")
            return
        }
        when (setting) {
            "채팅알림" -> {
                if (value !in setOf("켜기", "끄기")) {
                    sender.sendMessage("값은 켜기 또는 끄기로 입력해야 합니다.")
                    return
                }
                players.update(target.uniqueId, "preferences.chat", value == "켜기")
            }
            "후원알림" -> {
                if (value !in setOf("켜기", "끄기")) {
                    sender.sendMessage("값은 켜기 또는 끄기로 입력해야 합니다.")
                    return
                }
                players.update(target.uniqueId, "preferences.donations", value == "켜기")
            }
            "메세지대상" -> {
                if (value !in setOf("전체", "스트리머만")) {
                    sender.sendMessage("값은 전체 또는 스트리머만으로 입력해야 합니다.")
                    return
                }
                players.update(target.uniqueId, "preferences.audience", if (value == "전체") NotificationAudience.SERVER.name else NotificationAudience.OWNER.name)
            }
            "채널이름" -> {
                val platform = args.getOrNull(2)?.let(StreamingPlatform::parse)
                val display = args.drop(3).joinToString(" ").ifBlank { null }
                val identity = platform?.let { runtime.identity(target.uniqueId, it) }
                if (identity == null || display.isNullOrBlank()) {
                    sender.sendMessage("사용법: /$commandName <플레이어> 채널이름 <플랫폼> <이름>")
                    return
                }
                players.putConnection(target.uniqueId, identity.copy(displayName = display))
            }
            else -> {
                sender.sendMessage("알 수 없는 설정입니다.")
                return
            }
        }
        messages.sendRaw(sender, "<green>${target.name} 설정을 변경했습니다.</green>")
    }

    override fun tabComplete(sender: CommandSender, alias: String, args: Array<out String>): List<String> {
        val choices = when (args.size) {
            1 -> listOf("후원", "후원테스트", "플러그인초기화") + Bukkit.getOnlinePlayers().map(Player::getName)
            2 -> when {
                args[0] in setOf("후원", "후원테스트") -> (1000..10000 step 1000).map(Int::toString)
                Bukkit.getPlayerExact(args[0]) != null -> listOf("채팅알림", "후원알림", "메세지대상", "채널이름")
                else -> emptyList()
            }
            3 -> when {
                args[0] == "후원테스트" -> Bukkit.getOnlinePlayers().map(Player::getName)
                args[1] in setOf("채팅알림", "후원알림") -> listOf("켜기", "끄기")
                args[1] == "메세지대상" -> listOf("스트리머만", "전체")
                args[1] == "채널이름" -> StreamingPlatform.entries.map(StreamingPlatform::koreanName)
                else -> emptyList()
            }
            else -> emptyList()
        }
        return choices.filter { it.startsWith(args.lastOrNull().orEmpty(), true) }
    }
}
