package kr.astar.onair.velocity

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.util.UUID

class StreamProtocolTest {
    @Test
    fun syncCarriesPersistedConnections() {
        val message = StreamProtocol.Message(
            type = StreamProtocol.Type.SYNC,
            ownerId = UUID.fromString("00000000-0000-0000-0000-000000000001").toString(),
            connections = listOf(
                StreamProtocol.Connection("CHZZK", "channel-id", "streamer")
            )
        )

        assertEquals(message, StreamProtocol.decode(StreamProtocol.encode(message)))
    }

    @Test
    fun syncRequiresConnectionSnapshot() {
        val message = StreamProtocol.Message(
            type = StreamProtocol.Type.SYNC,
            ownerId = UUID.fromString("00000000-0000-0000-0000-000000000001").toString()
        )

        assertNull(StreamProtocol.decode(StreamProtocol.encode(message)))
    }
}
