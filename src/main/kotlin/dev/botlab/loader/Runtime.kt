package dev.botlab.loader

import net.minecraft.client.gui.GuiGraphicsExtractor
import java.nio.file.Path

/** Added to Minecraft by our mixin: the same actions as a left and a right click. */
interface PlayerActions {
    fun `botlab$attack`()
    fun `botlab$use`()
}

/** The reloadable part of BotLab, as the loader sees it. All calls happen on the client thread. */
interface Runtime {
    /** Name of the bot that is running, if any. */
    val running: String?

    fun onTick()
    fun onFrame()
    fun onHud(graphics: GuiGraphicsExtractor)
    fun onDisconnect(reason: String?)

    /** Handles "/bot ..." and the control server. Returns text to show. */
    fun handle(command: String, argument: String): String

    fun shutdown(reason: String)
}

/** Implemented by the runtime as a class named [ENTRY]. */
interface RuntimeFactory {
    /** [classes] are the names of every reloadable class, so the runtime can find the bots. */
    fun create(folder: Path, loader: ClassLoader, classes: Set<String>): Runtime

    companion object {
        const val ENTRY = "dev.botlab.BotLab"
    }
}
