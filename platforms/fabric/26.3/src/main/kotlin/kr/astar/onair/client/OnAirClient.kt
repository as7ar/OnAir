package kr.astar.onair.client

import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.minecraft.resources.Identifier
import net.minecraft.client.Minecraft

object OnAirClient : ClientModInitializer {
    override fun onInitializeClient() {
        OnAirClientCommon.screenSetter = { screen -> Minecraft.getInstance().gui.setScreenAndShow(screen) }
        OnAirClientCommon.initialize()
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("onair", "donations")) { graphics, _ ->
            OnAirClientCommon.render(graphics)
        }
    }
}
