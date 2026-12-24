package kr.astar.onair.velocity

import com.google.gson.Gson
import com.google.gson.JsonParseException
import java.util.UUID

object StreamProtocol {
    const val CHANNEL = "onair:main"
    private const val VERSION = 2
    private val gson = Gson()

    enum class Type {
        CONNECT, DISCONNECT, SYNC, SYNCED, CONNECTED, DISCONNECTED, CHAT, DONATION, SUBSCRIPTION, FAILURE
    }

    data class Connection(
        val platform: String,
        val channelId: String,
        val displayName: String
    )

    data class Message(
        val type: Type,
        val ownerId: String,
        val platform: String? = null,
        val channelId: String? = null,
        val displayName: String? = null,
        val nickname: String? = null,
        val content: String? = null,
        val amount: Double? = null,
        val month: Int? = null,
        val tier: Int? = null,
        val tierName: String? = null,
        val connections: List<Connection>? = null,
        val version: Int = VERSION
    ) {
        fun owner(): UUID? = runCatching { UUID.fromString(ownerId) }.getOrNull()
    }

    fun encode(message: Message): ByteArray = gson.toJson(message).toByteArray(Charsets.UTF_8)

    fun decode(data: ByteArray): Message? {
        if (data.isEmpty() || data.size > 32766) return null
        return try {
            gson.fromJson(String(data, Charsets.UTF_8), Message::class.java)
                ?.takeIf { message ->
                    message.version == VERSION &&
                        message.type != null &&
                        message.owner() != null &&
                        message.platform?.let { it.isNotBlank() && it.length <= 32 } != false &&
                        message.channelId?.length?.let { it <= 256 } != false &&
                        message.displayName?.length?.let { it <= 128 } != false &&
                        message.nickname?.length?.let { it <= 128 } != false &&
                        message.content?.length?.let { it <= 8192 } != false &&
                        when (message.type) {
                            Type.SYNC -> message.connections?.let { connections ->
                                connections.size <= 16 && connections.all { connection ->
                                    connection.platform.isNotBlank() && connection.platform.length <= 32 &&
                                        connection.channelId.isNotBlank() && connection.channelId.length <= 256 &&
                                        connection.displayName.length <= 128
                                }
                            } == true
                            Type.SYNCED -> true
                            Type.CONNECT, Type.DISCONNECT, Type.CONNECTED, Type.DISCONNECTED,
                            Type.CHAT, Type.DONATION, Type.SUBSCRIPTION, Type.FAILURE ->
                                !message.platform.isNullOrBlank()
                        } &&
                        (message.type != Type.CONNECT && message.type != Type.CONNECTED ||
                            !message.channelId.isNullOrBlank()) &&
                        (message.type != Type.DONATION ||
                            message.amount?.let { it.isFinite() && it >= 0.0 } == true) &&
                        (message.type != Type.SUBSCRIPTION ||
                            (message.month ?: 0) >= 0 && (message.tier ?: 0) >= 0)
                }
        } catch (_: RuntimeException) {
            null
        }
    }
}
