package dev.botlab

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor

/** The panel in the corner while a bot runs. */
object Overlay {
    private const val ACCENT = 0xFFFF7A59.toInt()
    private const val PANEL = 0xD0141418.toInt()
    private const val TEXT = 0xFFF2F2F2.toInt()
    private const val DIM = 0xFFA6A6AE.toInt()

    fun draw(graphics: GuiGraphicsExtractor, stats: Stats) {
        val font = Minecraft.getInstance().font
        val rows = stats.counts.map { (label, count) ->
            val rate = stats.perHour(label)?.let { "  %,d/h".format(it) } ?: ""
            label to "%,d".format(count) + rate
        } + ("Running" to stats.time)
        val title = stats.bot.replaceFirstChar(Char::uppercase) + " bot"
        val width = maxOf(120, font.width(title), font.width(stats.status), rows.maxOf { font.width(it.first) + font.width(it.second) + 12 }) + 16
        val height = 34 + rows.size * 11
        val x = 6
        val y = 6
        graphics.fill(x, y, x + width, y + height, PANEL)
        graphics.fill(x, y, x + 2, y + height, ACCENT)
        graphics.text(font, title, x + 9, y + 6, ACCENT)
        graphics.text(font, stats.status, x + 9, y + 17, TEXT)
        rows.forEachIndexed { i, (label, value) ->
            val rowY = y + 31 + i * 11
            graphics.text(font, label, x + 9, rowY, DIM)
            graphics.text(font, value, x + width - 7 - font.width(value), rowY, TEXT)
        }
    }
}
