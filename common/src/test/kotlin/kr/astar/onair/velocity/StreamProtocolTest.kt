package kr.astar.onair.velocity

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.UUID

class StreamProtocolTest {
    @Test
    fun syncRequestDoesNotCarryConnectionData() {
        val message = StreamProtocol.Message(
            type = StreamProtocol.Type.SYNC,
            ownerId = UUID.fromString("00000000-0000-0000-0000-000000000001").toString()
        )

        assertEquals(message, StreamProtocol.decode(StreamProtocol.encode(message)))
    }

    @Test
    fun syncAcknowledgementRoundTrips() {
        val message = StreamProtocol.Message(
            type = StreamProtocol.Type.SYNCED,
            ownerId = UUID.fromString("00000000-0000-0000-0000-000000000001").toString()
        )

        assertEquals(message, StreamProtocol.decode(StreamProtocol.encode(message)))
    }

}
