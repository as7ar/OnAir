package kr.astar.onair.velocity

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

object VeloChannel {
    const val CHANNEL = "onair:main"
    const val SYNC = "sync"
    const val SAVE = "save"
    const val REMOVE = "remove"
    const val REJECT = "reject"

    fun encode(fields: List<String>): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { output ->
            output.writeInt(fields.size)
            fields.forEach(output::writeUTF)
        }
        return bytes.toByteArray()
    }

    fun decode(data: ByteArray): List<String>? = runCatching {
        DataInputStream(ByteArrayInputStream(data)).use { input ->
            val size = input.readInt()
            require(size in 1..64)
            List(size) { input.readUTF() }
        }
    }.getOrNull()
}
