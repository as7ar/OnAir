package kr.astar.onair.velocity

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.UUID

class StreamProtocolTest {
    @Test
    fun backendReadyPacketRoundTrips() {
        val message = StreamProtocol.Message(
            type = StreamProtocol.Type.READY,
            ownerId = UUID.fromString("00000000-0000-0000-0000-000000000001").toString()
        )

        assertEquals(message, StreamProtocol.decode(StreamProtocol.encode(message)))
    }

    @Test
    fun restorePacketRoundTrips() {
        val message = StreamProtocol.Message(
            type = StreamProtocol.Type.RESTORE,
            ownerId = UUID.fromString("00000000-0000-0000-0000-000000000001").toString(),
            platform = "CHZZK",
            channelId = "channel-id",
            displayName = "streamer"
        )

        assertEquals(message, StreamProtocol.decode(StreamProtocol.encode(message)))
    }

    @Test
    fun connectionStatePacketRoundTrips() {
        val message = StreamProtocol.Message(
            type = StreamProtocol.Type.CONNECTED,
            ownerId = UUID.fromString("00000000-0000-0000-0000-000000000001").toString(),
            platform = "CHZZK",
            channelId = "channel-id",
            displayName = "streamer"
        )

        assertEquals(message, StreamProtocol.decode(StreamProtocol.encode(message)))
    }

}
