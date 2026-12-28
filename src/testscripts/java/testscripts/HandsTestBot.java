package testscripts;

import java.util.List;

import dev.botlab.Bot;
import dev.botlab.Game;
import dev.botlab.Move;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.item.Items;

/** Checks the calls for mobs, chat, keys and hands. The game test sets the world up first. */
public class HandsTestBot implements Bot {
	private Game game;

	@Override
	public void play(Game game) {
		this.game = game;
		LocalPlayer player = game.getPlayer();

		List<Mob> mobs = game.mobs(16);
		expect("finds both mobs, nearest first: " + mobs, mobs.size() == 2 && mobs.getFirst() instanceof Pig);
		expect("finds one kind", game.entities(Sheep.class, 16).size() == 1);
		expect("respects the radius", game.mobs(4).size() == 1);
		expect("doesn't count itself as another player", game.players(50).isEmpty());
		expect("sees the pig", game.canSee(mobs.getFirst()));
		expect("doesn't see the sheep behind the wall", !game.canSee(mobs.getLast()));
		game.look(() -> mobs.getFirst().getBoundingBox().getCenter());
		expect("the pig is under the crosshair", game.waitFor(40, () -> game.getTarget() == mobs.getFirst()));
		game.stopLooking();

		game.command("me one"); // anyone may use /me
		String line = game.waitForChat(40, it -> it.startsWith("* ") && it.endsWith(" one"));
		expect("hears the answer to a command: " + line, line != null);
		game.command("/me two");
		expect("a slash is fine too", game.waitForChat(40, it -> it.startsWith("* ") && it.endsWith(" two")) != null);
		game.chat("hello from the test");
		expect("hears its own chat", game.waitForChat(40, it -> it.contains("hello from the test")) != null);
		expect("gives up when nothing comes", game.waitForChat(10, it -> it.contains("never")) == null);

		game.selectSlot(3);
		expect("slot 3 holds the diamonds", player.getMainHandItem().is(Items.DIAMOND) && player.getMainHandItem().getCount() == 5);
		game.swapHands();
		expect("swapped to the other hand", player.getOffhandItem().is(Items.DIAMOND) && player.getMainHandItem().isEmpty());
		game.swapHands();
		game.drop(false);
		game.waitTicks(3);
		expect("dropped one", game.count(Items.DIAMOND) == 4);
		game.drop(true);
		game.waitTicks(3);
		expect("dropped the rest", game.count(Items.DIAMOND) == 0);

		game.press(Move.SNEAK);
		game.waitTicks(3);
		expect("sneaks", player.isCrouching());
		game.press(Move.FORWARD, Move.SPRINT);
		game.waitTicks(6);
		expect("sprints and stands up", player.isSprinting() && !player.isCrouching());
		game.release();
		game.waitTicks(10);

		// With "toggle" on in Minecraft's options, holding and letting go must still work.
		game.mc.options.toggleCrouch().set(true);
		try {
			game.press(Move.SNEAK);
			game.waitTicks(3);
			game.press(Move.SNEAK);
			game.waitTicks(3);
			expect("keeps sneaking with toggle on", player.isCrouching());
			game.release();
			game.waitTicks(3);
			expect("lets go with toggle on", !player.isCrouching());
		} finally {
			game.release();
			game.mc.options.toggleCrouch().set(false);
		}

		expect("has food", game.hold(Items.GOLDEN_APPLE));
		game.holdUse(true);
		boolean eaten = game.waitFor(60, () -> game.count(Items.GOLDEN_APPLE) == 0);
		game.holdUse(false);
		expect("eats by holding right-click", eaten);
		game.selectSlot(5);
		game.use();
		expect("one right-click throws one snowball", game.waitFor(10, () -> game.count(Items.SNOWBALL) == 2));
		game.stats.add("All passed");
	}

	private void expect(String what, boolean ok) {
		if (!ok) throw game.fail("FAILED: " + what);
	}
}
