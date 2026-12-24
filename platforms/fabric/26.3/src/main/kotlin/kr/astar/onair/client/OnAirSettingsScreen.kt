package kr.astar.onair.client

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component

class OnAirSettingsScreen private constructor(
    admin: Boolean,
    chatEnabled: Boolean,
    donationsEnabled: Boolean,
    serverAudience: Boolean,
    hudPosition: Int,
    connections: List<String>,
    titleEnabled: Boolean
) : OnAirSettingsScreenBase(admin, chatEnabled, donationsEnabled, serverAudience, hudPosition, connections, titleEnabled) {

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(graphics, mouseX, mouseY, delta)
        renderCanvas(graphics, mouseX, mouseY)
    }

    companion object {
        fun user(chatEnabled: Boolean, donationsEnabled: Boolean, serverAudience: Boolean, hudPosition: Int, connections: List<String>) =
            OnAirSettingsScreen(false, chatEnabled, donationsEnabled, serverAudience, hudPosition, connections, false)

        fun admin(titleEnabled: Boolean) =
            OnAirSettingsScreen(true, true, true, false, 0, emptyList(), titleEnabled)
    }
}
