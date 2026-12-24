package kr.astar.onair.client

import net.minecraft.client.gui.GuiGraphicsExtractor

class OnAirSettingsScreen private constructor(
    admin: Boolean,
    chatEnabled: Boolean,
    donationsEnabled: Boolean,
    serverAudience: Boolean,
    hudPosition: Int,
    connections: List<String>,
    titleEnabled: Boolean
) : OnAirSettingsScreenBase(admin, chatEnabled, donationsEnabled, serverAudience, hudPosition, connections, titleEnabled) {

    override fun extractRenderState(graphics: GuiGraphicsExtractor) {
        super.extractRenderState(graphics)
        renderCanvas(graphics, graphics.mouseX(), graphics.mouseY())
    }

    companion object {
        fun user(chatEnabled: Boolean, donationsEnabled: Boolean, serverAudience: Boolean, hudPosition: Int, connections: List<String>) =
            OnAirSettingsScreen(false, chatEnabled, donationsEnabled, serverAudience, hudPosition, connections, false)

        fun admin(titleEnabled: Boolean) =
            OnAirSettingsScreen(true, true, true, false, 0, emptyList(), titleEnabled)
    }
}
