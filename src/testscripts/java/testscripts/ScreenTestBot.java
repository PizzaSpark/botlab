package testscripts;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import dev.botlab.Bot;
import dev.botlab.Game;
import dev.botlab.SidebarLine;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

/** Checks the sidebar, menus and screenshots. The game test sets the world up first. */
public class ScreenTestBot implements Bot {
	private Game game;

	@Override
	public void play(Game game) {
		this.game = game;
		expect("finds the ground", game.findBlocks(2, it -> it.is(Blocks.GRASS_BLOCK)).size() == 25);
		expect("title: " + game.getSidebarTitle(), game.getSidebarTitle().equals("SKYBLOCK"));
		List<SidebarLine> lines = game.getSidebar();
		expect("lines, highest first: " + lines, lines.equals(List.of(new SidebarLine("Purse: 1,234", "9"), new SidebarLine("Coins", "3"))));

		expect("no menu yet", !game.isMenuOpen() && game.getMenuTitle().isEmpty());
		game.open(game.getFeet().offset(0, 0, 2));
		expect("the menu's title: " + game.getMenuTitle(), game.waitForMenu(20, it -> it.equals("Bazaar")));
		expect("27 slots, without its own", game.getMenuItems().size() == 27);
		List<String> text = game.describe(game.getMenuItems().get(3));
		expect("name and lines of an item: " + text, text.equals(List.of("Wheat", "Price: 6 coins")));
		expect("doesn't click what isn't there", !game.clickItem(it -> it.is(Items.BEDROCK)));
		expect("clicks", game.clickItem(it -> game.describe(it).contains("Price: 6 coins")));
		expect("the click picked it up", game.getPlayer().containerMenu.getCarried().is(Items.WHEAT));
		expect("clicks back", game.clickItem(it -> it.is(Items.STONE)));
		game.close();
		expect("closed", !game.isMenuOpen());

		game.open(game.getFeet().offset(0, 0, 2));
		int taken = game.withdraw(it -> it.is(Items.APPLE));
		expect("takes 70 apples out: " + taken, taken == 70 && game.count(Items.APPLE) == 70);
		int stored = game.deposit(it -> it.is(Items.APPLE));
		expect("and puts them back: " + stored, stored == 70 && game.count(Items.APPLE) == 0);
		game.close();

		Path picture = game.screenshot("game test");
		expect("saves a picture", Files.exists(picture));
		game.stats.add("All passed");
	}

	private void expect(String what, boolean ok) {
		if (!ok) throw game.fail("FAILED: " + what);
	}
}
