package kr.astar.onair.connector.platforms

import kr.astar.api.toonLiv.Toonation
import kr.astar.api.toonLiv.ToonationBuilder
import kr.astar.api.toonLiv.exception.TokenNotFound
import kr.astar.onair.OnAir
import kr.astar.onair.connector.AbstractConnector
import kr.astar.onair.data.ConnectionManager
import kr.astar.onair.enums.Platforms
import kr.astar.onair.listeners.platforms.ToonationListener
import kr.astar.onair.utils.ConfigSet
import kr.astar.onair.utils.Temp
import kr.astar.onair.utils.Utils.asynchronously
import kr.astar.onair.utils.Utils.runTask
import kr.astar.onair.utils.Utils.sendMessage
import kr.astar.onair.utils.Utils.translate
import org.bukkit.entity.Player
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class TnConnector(
    private val display: String
) : AbstractConnector(Platforms.TOONATION) {

    override fun connect(player: Player, id: String) = safeRun(player) {
        withUserData(player) { user, config ->
            if (!ConnectionManager.connectionCheck(player, id)) return@withUserData

            val first = config.getBoolean("user.connection.toonation.first", true)
            val generation = generations.computeIfAbsent(player.uniqueId) { AtomicLong() }.incrementAndGet()

            asynchronously {
                val channel = runCatching {
                    Temp.getTempAsString(display) ?: Toonation.getStreamerAsync(display).get()
                        ?.nickname
                        ?.also { Temp.addTemp(display, it) }
                }.getOrNull()

                runTask {
                    if (!player.isOnline || generations[player.uniqueId]?.get() != generation) return@runTask

                    if (channel.isNullOrBlank()) {
                        player.sendMessage(translate("command.oa.connection.tn.channelid"), true)
                        return@runTask
                    }

                    try {
                        val builder = ToonationBuilder()
                            .setDebug(ConfigSet.debug)
                            .setKey(id)

                        val client: Toonation = if (first) {
                            builder.addListener(ToonationListener()).build()
                        } else {
                            builder.build()
                        }

                        OnAir.tn[player.uniqueId] = client
                        user.connect(platform, id, channel)
                        player.sendMessage(
                            translate("alert.connection.toonation", mapOf("name" to channel)),
                            true
                        )
                    } catch (e: TokenNotFound) {
                        player.sendMessage(translate("alert.not.exist.channel"), true)
                    } catch (e: Exception) {
                        player.sendMessage(
                            translate("command.got.problems", mapOf("err" to (e.message ?: "unknown"))),
                            true
                        )
                        plugin.logger.severe("Failed to connect Toonation for ${player.name}: ${e.message}")
                        e.printStackTrace()
                    }
                }
            }
        }
    }

    override fun disconnect(player: Player) {
        generations.computeIfAbsent(player.uniqueId) { AtomicLong() }.incrementAndGet()
        disconnect(player, platform)
    }

    companion object {
        private val generations = ConcurrentHashMap<UUID, AtomicLong>()
    }
}
