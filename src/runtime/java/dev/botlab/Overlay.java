package dev.botlab;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** The panel in the corner while a bot runs. */
final class Overlay {
	private static final int ACCENT = 0xFFFF7A59;
	private static final int PANEL = 0xD0141418;
	private static final int TEXT = 0xFFF2F2F2;
	private static final int DIM = 0xFFA6A6AE;

	private record Row(String label, String value) {
	}

	private Overlay() {
	}

	/** Draws one bot's panel and returns how tall it is. */
	static int draw(GuiGraphicsExtractor graphics, Stats stats, int y) {
		Font font = Minecraft.getInstance().font;
		List<Row> rows = new ArrayList<>();
		stats.getCounts().forEach((label, count) -> {
			OptionalLong rate = stats.perHour(label);
			rows.add(new Row(label, String.format("%,d", count) + (rate.isPresent() ? String.format("  %,d/h", rate.getAsLong()) : "")));
		});
		rows.add(new Row("Running", stats.getTime()));

		String title = Character.toUpperCase(stats.getBot().charAt(0)) + stats.getBot().substring(1) + " bot";
		int width = Math.max(120, Math.max(font.width(title), font.width(stats.getStatus())));
		for (Row row : rows) width = Math.max(width, font.width(row.label()) + font.width(row.value()) + 12);
		width += 16;
		int height = 34 + rows.size() * 11;
		int x = 6;
		graphics.fill(x, y, x + width, y + height, PANEL);
		graphics.fill(x, y, x + 2, y + height, ACCENT);
		graphics.text(font, title, x + 9, y + 6, ACCENT);
		graphics.text(font, stats.getStatus(), x + 9, y + 17, TEXT);
		int rowY = y + 31;
		for (Row row : rows) {
			graphics.text(font, row.label(), x + 9, rowY, DIM);
			graphics.text(font, row.value(), x + width - 7 - font.width(row.value()), rowY, TEXT);
			rowY += 11;
		}
		return height;
	}
}
