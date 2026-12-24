package kr.astar.onair.client

import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.minecraft.resources.Identifier

object OnAirClient : ClientModInitializer {
    override fun onInitializeClient() {
        OnAirClientCommon.initialize()
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("onair", "donations")) { graphics, _ ->
            OnAirClientCommon.render(graphics)
        }
    }
}
