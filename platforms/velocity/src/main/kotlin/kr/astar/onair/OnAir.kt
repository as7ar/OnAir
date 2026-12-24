package kr.astar.onair

import com.google.inject.Inject
import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.event.connection.PluginMessageEvent
import com.velocitypowered.api.event.player.ServerPostConnectEvent
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent
import com.velocitypowered.api.plugin.Plugin
import com.velocitypowered.api.plugin.annotation.DataDirectory
import com.velocitypowered.api.proxy.ProxyServer
import com.velocitypowered.api.proxy.ServerConnection
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier
import kr.astar.onair.utils.VeloUtils
import kr.astar.onair.velocity.ConnectionData
import kr.astar.onair.velocity.VeloChannel
import org.slf4j.Logger
import templates.BuildConstants
import java.nio.charset.StandardCharsets
import java.nio.file.Path

@Plugin(
    id = "onair",
    name = "OnAir-Velo",
    version = BuildConstants.VERSION,
    url = "https://grassproject.github.io",
    authors = ["AS7AR"]
)
class OnAir @Inject constructor(
    val server: ProxyServer,
    val logger: Logger,
    @DataDirectory val directory: Path
) {
    val identifier = MinecraftChannelIdentifier.from(VeloChannel.CHANNEL)
    private val register = MinecraftChannelIdentifier.create("minecraft", "register")

    @Subscribe
    fun onProxyInitialization(event: ProxyInitializeEvent) {
        VeloUtils.load(directory)
        server.channelRegistrar.register(identifier)
    }

    @Subscribe
    fun onPluginMessage(event: PluginMessageEvent) {
        if (event.identifier != identifier) return
        event.result = PluginMessageEvent.ForwardResult.handled()

        val source = event.source as? ServerConnection ?: return
        val fields = VeloChannel.decode(event.data) ?: return
        val playerId = source.player.uniqueId
        val platform = fields.getOrNull(1) ?: return

        when (fields[0]) {
            VeloChannel.SAVE -> {
                if (fields.size != 4) return
                if (VeloUtils.save(playerId, platform, ConnectionData(fields[3], fields[2]))) return
                source.sendPluginMessage(identifier, VeloChannel.encode(listOf(VeloChannel.REJECT, platform)))
            }

            VeloChannel.REMOVE -> VeloUtils.remove(playerId, platform)
        }
    }

    @Subscribe
    fun onServerConnected(event: ServerPostConnectEvent) {
        val playerId = event.player.uniqueId
        val connection = event.player.currentServer.orElse(null) ?: return
        val entries = VeloUtils.connections(playerId).flatMap { (platform, data) ->
            listOf(platform, data.id, data.display)
        }
        val message = listOf(VeloChannel.SYNC, VeloUtils.isKnown(playerId).toString()) + entries

        connection.sendPluginMessage(register, VeloChannel.CHANNEL.toByteArray(StandardCharsets.UTF_8))
        if (connection.sendPluginMessage(identifier, VeloChannel.encode(message))) return
        logger.warn("Failed to send connection data: player={}, server={}", playerId, connection.serverInfo.name)
    }
}
