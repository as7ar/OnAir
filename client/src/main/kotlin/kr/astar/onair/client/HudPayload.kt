package kr.astar.onair.client

import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.Identifier

class HudPayload(val data: ByteArray) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<HudPayload> = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<HudPayload>(
            Identifier.fromNamespaceAndPath("onair", "hud")
        )
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, HudPayload> = StreamCodec.of(
            { buffer, payload -> buffer.writeBytes(payload.data) },
            { buffer -> HudPayload(ByteArray(buffer.readableBytes()).also { buffer.readBytes(it) }) }
        )
    }
}
