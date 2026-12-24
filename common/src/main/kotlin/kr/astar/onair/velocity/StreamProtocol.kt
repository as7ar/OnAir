package kr.astar.onair.velocity

import com.google.gson.Gson
import com.google.gson.JsonParseException
import java.util.UUID

object StreamProtocol {
    const val CHANNEL = "onair:main"
    private const val VERSION = 1
    private val gson = Gson()

    enum class Type {
        CONNECT, DISCONNECT, SYNC, CONNECTED, DISCONNECTED, CHAT, DONATION, SUBSCRIPTION, FAILURE
    }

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
        val version: Int = VERSION
    ) {
        fun owner(): UUID? = runCatching { UUID.fromString(ownerId) }.getOrNull()
    }

    fun encode(message: Message): ByteArray = gson.toJson(message).toByteArray(Charsets.UTF_8)

    fun decode(data: ByteArray): Message? {
        if (data.isEmpty() || data.size > 32766) return null
        return try {
            gson.fromJson(String(data, Charsets.UTF_8), Message::class.java)
                ?.takeIf { it.version == VERSION && it.type != null && it.owner() != null }
        } catch (_: JsonParseException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
