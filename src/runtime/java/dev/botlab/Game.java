package dev.botlab;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;
import java.util.stream.StreamSupport;

import dev.botlab.loader.BotLabLoader;
import dev.botlab.loader.PlayerActions;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.Screenshot;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.numbers.NumberFormat;
import net.minecraft.network.chat.numbers.StyledFormat;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import org.jspecify.annotations.Nullable;

/**
 * Everything a script can see and do. It plays through the same keys, clicks and camera turns a
 * person uses.
 *
 * <p>Methods marked "Waits" take game time: the script pauses there while the game goes on. The
 * others answer at once.
 *
 * <p>A script may read anything from Minecraft directly through {@link #mc}. To <em>change</em>
 * something BotLab has no method for, wrap it in {@link #onGame}.
 */
public final class Game {
	/** Minecraft itself, for anything BotLab doesn't cover. */
	public final Minecraft mc = Minecraft.getInstance();
	/** Counts shown on the panel: {@code stats.add("Harvested")}. */
	public final Stats stats;

	private final BotRun run;

	private final Controls controls;

	Game(BotRun run, Stats stats, Controls controls) {
		this.run = run;
		this.stats = stats;
		this.controls = controls;
	}

	/** Every method that plays goes through this, so two scripts can't pull the player both ways. */
	private void takeControls() {
		run.checkAbandoned();
		controls.take(stats);
	}

	void giveUpControls() {
		stopLooking();
		release();
		controls.giveUp(stats);
	}

	public LocalPlayer getPlayer() {
		run.checkAbandoned();
		if (mc.player == null) throw new BotFailed("Not in a world");
		return mc.player;
	}

	public ClientLevel getLevel() {
		run.checkAbandoned();
		if (mc.level == null) throw new BotFailed("Not in a world");
		return mc.level;
	}

	/** What the panel says the bot is doing. */
	public String getStatus() {
		return stats.getStatus();
	}

	public void setStatus(String status) {
		stats.setStatus(status);
	}

	// ------------------------------------------------------------ time

	/** Waits one game tick (1/20 second). Every loop needs this or another waiting call. */
	public void tick() {
		run.tick();
		checkHealth();
		events.deliver();
	}

	/** Waits this many ticks. */
	public void waitTicks(int ticks) {
		for (int i = 0; i < ticks; i++) tick();
	}

	/** Waits until something is true, for at most this many ticks. Returns whether it happened. */
	public boolean waitFor(int ticks, BooleanSupplier done) {
		for (int i = 0; i < ticks; i++) {
			if (done.getAsBoolean()) return true;
			tick();
		}
		return done.getAsBoolean();
	}

	/** Ends the script and shows the reason. Write {@code throw game.fail("why")}. */
	public BotFailed fail(String message) {
		throw new BotFailed(message);
	}

	/** Shows a message in your own chat. Nobody else sees it. */
	public void say(String text) {
		onGame(() -> BotLabLoader.say(text));
	}

	/** Runs something on the game's own thread, which clicks, menus and screens need. */
	public void onGame(Runnable action) {
		run.onGame(() -> {
			action.run();
			return null;
		});
	}

	// ------------------------------------------------------------ chat

	/** Sends a chat message. Everyone sees it. */
	public void chat(String message) {
		if (message.isBlank()) return;
		if (message.length() > 256) throw fail("Chat messages can't be longer than 256 characters");
		onGame(() -> getPlayer().connection.sendChat(message));
	}

	/** Runs a server command, such as "home". The slash is optional. */
	public void command(String command) {
		onGame(() -> getPlayer().connection.sendCommand(command.startsWith("/") ? command.substring(1) : command));
	}

	/** Waits for a new line in chat that matches, for at most this many ticks. Null if none came. */
	@Nullable
	public String waitForChat(int ticks, Predicate<String> matches) {
		Queue<String> lines = new ArrayDeque<>();
		listening.add(lines);
		try {
			for (int i = 0; i <= ticks; i++) {
				if (i > 0) tick();
				for (String line = lines.poll(); line != null; line = lines.poll()) {
					if (matches.test(line)) return line;
				}
			}
			return null;
		} finally {
			listening.remove(lines);
		}
	}

	// ------------------------------------------------------------ events
	//
	// Set these up at the start of play(). They run on the script's side, at its next pause, so a
	// handler may do anything the script may, waiting included. Other events wait until it's done.

	private final Events events = new Events();
	private final Events.Kind<String> chatLines = events.new Kind<>();
	private final Events.Kind<Float> damage = events.new Kind<>();
	private final Events.Kind<Integer> keys = events.new Kind<>();
	private final Events.Kind<BlockChange> blockChanges = events.new Kind<>();
	/** One queue for each {@link #waitForChat} going on. Compared by identity, since two can be equal. */
	private final Set<Queue<String>> listening = Collections.newSetFromMap(new IdentityHashMap<>());
	private float health = Float.NaN;

	/** Runs this for every new line in chat, from players or the server, without colors. */
	public void onChat(Consumer<String> handler) {
		chatLines.handle(handler);
	}

	/** Runs this when the player loses health, with how much. Two points are one heart. */
	public void onDamage(Consumer<Float> handler) {
		health = getPlayer().getHealth();
		damage.handle(handler);
	}

	/** Runs this when you press a key, such as InputConstants.KEY_G. Not while a menu or chat is open. */
	public void onKey(int key, Runnable handler) {
		keys.handle(pressed -> {
			if (pressed == key) handler.run();
		});
	}

	/** Runs this when a block in the loaded world changes, whoever changed it. */
	public void onBlockChange(Consumer<BlockChange> handler) {
		blockChanges.handle(handler);
	}

	private void checkHealth() {
		if (!damage.hasHandlers()) return;
		float now = getPlayer().getHealth();
		if (now < health) damage.happened(health - now);
		health = now;
	}

	void onChatLine(String text) {
		listening.forEach(lines -> lines.add(text));
		chatLines.happened(text);
	}

	void onKeyPressed(int key) {
		keys.happened(key);
	}

	void onBlockChanged(BlockPos pos, BlockState before, BlockState after) {
		if (blockChanges.hasHandlers()) blockChanges.happened(new BlockChange(pos, before, after));
	}

	// ------------------------------------------------------------ world

	/** The block at a position. */
	public BlockState block(BlockPos pos) {
		return getLevel().getBlockState(pos);
	}

	/** The block space the player's feet are in. Farmland is slightly low, hence the nudge up. */
	public BlockPos getFeet() {
		LocalPlayer player = getPlayer();
		return BlockPos.containing(player.getX(), player.getY() + 0.2, player.getZ());
	}

	/** Matching blocks around the player, up to 4 above or below, nearest first. */
	public List<BlockPos> findBlocks(int radius, Predicate<BlockState> matches) {
		return findBlocks(radius, 4, matches);
	}

	/** Matching blocks around the player, nearest first. */
	public List<BlockPos> findBlocks(int radius, int height, Predicate<BlockState> matches) {
		BlockPos here = getFeet();
		return BlockPos.betweenClosedStream(here.offset(-radius, -height, -radius), here.offset(radius, height, radius))
				.filter(pos -> matches.test(block(pos)))
				.map(BlockPos::immutable)
				.sorted(Comparator.comparingDouble(pos -> pos.distSqr(here)))
				.toList();
	}

	/** Items on the ground, nearest first. */
	public List<ItemEntity> droppedItems(double radius) {
		return entities(ItemEntity.class, radius);
	}

	/** Other players, nearest first. On many servers, some characters run by the server count as players too. */
	public List<Player> players(double radius) {
		return entities(Player.class, radius);
	}

	/** Animals, monsters, villagers and other mobs, nearest first. */
	public List<Mob> mobs(double radius) {
		return entities(Mob.class, radius);
	}

	/** Anything of one kind, nearest first, such as {@code entities(Sheep.class, 16)}. Never the player itself. */
	public <T extends Entity> List<T> entities(Class<T> kind, double radius) {
		LocalPlayer player = getPlayer();
		return StreamSupport.stream(getLevel().entitiesForRendering().spliterator(), false)
				.filter(kind::isInstance).map(kind::cast)
				.filter(it -> it != player && it.isAlive() && it.distanceTo(player) < radius)
				.sorted(Comparator.comparingDouble(it -> it.distanceTo(player)))
				.toList();
	}

	/** Whether the player has a clear line to it, with no blocks in between. */
	public boolean canSee(Entity entity) {
		return getPlayer().hasLineOfSight(entity);
	}

	/** The player, mob or other entity under the crosshair, or null if none is in reach. */
	@Nullable
	public Entity getTarget() {
		return mc.hitResult instanceof EntityHitResult hit ? hit.getEntity() : null;
	}

	/** The middle of a block space. */
	public Vec3 center(BlockPos pos) {
		return Vec3.atCenterOf(pos);
	}

	/** Middle of the block's visible shape. */
	private Vec3 aimPoint(BlockPos pos, @Nullable Direction face) {
		VoxelShape shape = block(pos).getShape(getLevel(), pos);
		if (shape.isEmpty()) return center(pos);
		AABB box = shape.bounds();
		Vec3 middle = box.getCenter();
		return new Vec3(pos.getX() + middle.x, pos.getY() + (face == Direction.UP ? box.maxY : middle.y), pos.getZ() + middle.z);
	}

	// ------------------------------------------------------------ screen

	/** The title above the sidebar on the right of the screen, without colors. Empty if there is none. */
	public String getSidebarTitle() {
		Objective sidebar = sidebar();
		return sidebar == null ? "" : plain(sidebar.getDisplayName());
	}

	/** The lines of the sidebar as you see them, top to bottom. Empty if there is none. */
	public List<SidebarLine> getSidebar() {
		Objective sidebar = sidebar();
		if (sidebar == null) return List.of();
		Scoreboard scoreboard = sidebar.getScoreboard();
		NumberFormat format = sidebar.numberFormatOrDefault(StyledFormat.SIDEBAR_DEFAULT);
		// The same order and limit as Minecraft's own sidebar.
		return scoreboard.listPlayerScores(sidebar).stream()
				.filter(it -> !it.isHidden())
				.sorted(Comparator.comparing(PlayerScoreEntry::value).reversed().thenComparing(PlayerScoreEntry::owner, String.CASE_INSENSITIVE_ORDER))
				.limit(15)
				.map(it -> new SidebarLine(
						plain(PlayerTeam.formatNameForTeam(scoreboard.getPlayersTeam(it.owner()), it.ownerName())), plain(it.formatValue(format))))
				.toList();
	}

	@Nullable
	private Objective sidebar() {
		Scoreboard scoreboard = getLevel().getScoreboard();
		PlayerTeam team = scoreboard.getPlayersTeam(getPlayer().getScoreboardName());
		Objective ofTeam = team == null ? null : team.getColor().map(color -> scoreboard.getDisplayObjective(color.displaySlot())).orElse(null);
		return ofTeam != null ? ofTeam : scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR);
	}

	private static String plain(Component text) {
		return ChatFormatting.stripFormatting(text.getString()).strip();
	}

	/** Waits. Saves what's on screen as botlab/screenshots/name.png and returns the file. */
	public Path screenshot(String name) {
		if (!name.matches("[A-Za-z0-9 _-]+")) throw fail("Screenshot names can only have letters, numbers, spaces, - and _");
		Path file = BotLabLoader.FOLDER.resolve("screenshots").resolve(name + ".png");
		CompletableFuture<Void> saved = new CompletableFuture<>();
		onGame(() -> Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), image -> {
			try (image) {
				Files.createDirectories(file.getParent());
				image.writeToFile(file);
				saved.complete(null);
			} catch (IOException e) {
				saved.completeExceptionally(e);
			}
		}));
		if (!waitFor(200, saved::isDone) || saved.isCompletedExceptionally()) throw fail("Couldn't save the screenshot " + name);
		return file;
	}

	// ------------------------------------------------------------ camera

	@Nullable
	private Supplier<Vec3> lookAt;
	private long lastFrame;

	/** Called for every drawn frame, so the camera moves smoothly at any frame rate. */
	void onFrame() {
		long now = System.nanoTime();
		double seconds = Math.clamp((now - lastFrame) / 1e9, 0, 0.05);
		lastFrame = now;
		if (lookAt == null || mc.gui.screen() != null) return;
		LocalPlayer player = getPlayer();
		Vec3 d = lookAt.get().subtract(player.getEyePosition());
		double yaw = Angles.wrap(Angles.yaw(d.x, d.z) - player.getYRot());
		double pitch = Angles.pitch(d.x, d.y, d.z) - player.getXRot();
		// turn() takes mouse movement, which Minecraft scales by 0.15.
		player.turn(Angles.step(yaw, seconds) / 0.15, Angles.step(pitch, seconds) / 0.15);
	}

	/** Keeps turning smoothly towards a point until told otherwise. The point may move. */
	public void look(Supplier<Vec3> point) {
		takeControls();
		lookAt = point;
	}

	/** Leaves the camera where it is. */
	public void stopLooking() {
		lookAt = null;
	}

	/** The block under the crosshair, or null if none is in reach. */
	@Nullable
	public BlockHitResult getCrosshair() {
		return mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK ? hit : null;
	}

	/** Waits. Turns until the crosshair is on the block. False if something is in the way. */
	public boolean aimAt(BlockPos pos) {
		return aimAt(pos, null);
	}

	/** Waits. Turns until the crosshair is on this side of the block. False if something is in the way. */
	public boolean aimAt(BlockPos pos, @Nullable Direction face) {
		look(() -> aimPoint(pos, face));
		return waitFor(30, () -> {
			BlockHitResult hit = getCrosshair();
			return hit != null && hit.getBlockPos().equals(pos) && (face == null || hit.getDirection() == face);
		});
	}

	// ------------------------------------------------------------ hands

	/** Waits. Breaks a block the way a player does. Returns whether it's gone. */
	public boolean breakBlock(BlockPos pos) {
		Block before = block(pos).getBlock();
		if (!aimAt(pos)) return false;
		onGame(() -> ((PlayerActions) mc).botlab$attack());
		tick();
		if (block(pos).getBlock() != before) return true;
		try {
			holdAttack(true);
			return waitFor(200, () -> block(pos).getBlock() != before);
		} finally {
			holdAttack(false);
		}
	}

	/** Holds or lets go of the attack key (left click). */
	public void holdAttack(boolean down) {
		takeControls();
		set(mc.options.keyAttack, down);
	}

	/** Holds or lets go of the use key (right click), to eat, draw a bow or keep placing. */
	public void holdUse(boolean down) {
		takeControls();
		set(mc.options.keyUse, down);
	}

	/** Waits. Right-clicks once with whatever is in hand, wherever the crosshair is. */
	public void use() {
		takeControls();
		onGame(() -> ((PlayerActions) mc).botlab$use());
		tick();
	}

	/** Waits. Right-clicks a block with whatever is in hand. False if something is in the way. */
	public boolean useOn(BlockPos pos) {
		return useOn(pos, null);
	}

	/** Waits. Right-clicks one side of a block. False if something is in the way. */
	public boolean useOn(BlockPos pos, @Nullable Direction face) {
		if (!aimAt(pos, face)) return false;
		onGame(() -> ((PlayerActions) mc).botlab$use());
		tick();
		return true;
	}

	// ------------------------------------------------------------ items

	/** Every inventory slot, hotbar first. Empty slots are empty stacks. */
	public List<ItemStack> getItems() {
		return getPlayer().getInventory().getNonEquipmentItems();
	}

	/** How many of an item the player carries. */
	public int count(Item item) {
		return getItems().stream().filter(stack -> stack.is(item)).mapToInt(ItemStack::getCount).sum();
	}

	/** How many inventory slots are empty. */
	public int getFreeSlots() {
		return (int) getItems().stream().filter(ItemStack::isEmpty).count();
	}

	/** Waits. Puts an item in hand, moving it to the hotbar if needed. False if there is none. */
	public boolean hold(Item item) {
		takeControls();
		LocalPlayer player = getPlayer();
		if (player.getMainHandItem().is(item)) return true;
		List<ItemStack> items = getItems();
		int slot = 0;
		while (slot < items.size() && !items.get(slot).is(item)) slot++;
		if (slot == items.size()) return false;
		int from = slot;
		onGame(() -> {
			Inventory inventory = player.getInventory();
			if (Inventory.isHotbarSlot(from)) {
				inventory.setSelectedSlot(from);
			} else {
				int hotbar = inventory.getSuitableHotbarSlot();
				mc.gameMode.handleContainerInput(player.inventoryMenu.containerId, from, hotbar, ContainerInput.SWAP, player);
				inventory.setSelectedSlot(hotbar);
			}
		});
		tick();
		return player.getMainHandItem().is(item);
	}

	/** Waits. Switches to a hotbar slot, 1 to 9 like the number keys. */
	public void selectSlot(int slot) {
		takeControls();
		if (slot < 1 || slot > 9) throw fail("Hotbar slots go from 1 to 9, not " + slot);
		onGame(() -> getPlayer().getInventory().setSelectedSlot(slot - 1));
		tick();
	}

	/** Waits. Drops one of the item in hand, or the whole stack. */
	public void drop(boolean wholeStack) {
		takeControls();
		onGame(() -> mc.gameMode.dropItem(getPlayer(), wholeStack));
		tick();
	}

	/** Waits. Swaps what's in the two hands. */
	public void swapHands() {
		takeControls();
		onGame(() -> getPlayer().connection.send(new ServerboundPlayerActionPacket(
				ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ZERO, Direction.DOWN)));
		waitTicks(3);
	}

	/** Waits. Walks to a chest, barrel or similar and opens it. */
	public void open(BlockPos pos) {
		walkNear(pos, 3.5);
		LocalPlayer player = getPlayer();
		if (!useOn(pos)) throw fail("Can't get a clear look at the chest at " + pos.toShortString());
		if (!waitFor(60, () -> player.containerMenu != player.inventoryMenu)) throw fail("The chest at " + pos.toShortString() + " didn't open");
		waitTicks(5);
	}

	/** Whether a chest or another menu is open. */
	public boolean isMenuOpen() {
		return getPlayer().containerMenu != getPlayer().inventoryMenu;
	}

	/** The title of what's on screen, without colors. Empty if no menu is open. */
	public String getMenuTitle() {
		return mc.gui.screen() == null ? "" : plain(mc.gui.screen().getTitle());
	}

	/** Waits for a menu with a matching title, for at most this many ticks, such as after a command that opens one. */
	public boolean waitForMenu(int ticks, Predicate<String> title) {
		if (!waitFor(ticks, () -> isMenuOpen() && title.test(getMenuTitle()))) return false;
		waitTicks(5); // the items come a moment after the menu
		return true;
	}

	/** What's in the open menu, slot by slot, without your own inventory. Empty slots are empty stacks. */
	public List<ItemStack> getMenuItems() {
		return menuSlots().stream().map(Slot::getItem).toList();
	}

	private List<Slot> menuSlots() {
		LocalPlayer player = getPlayer();
		if (!isMenuOpen()) throw fail("No menu is open");
		return player.containerMenu.slots.stream().filter(slot -> slot.container != player.getInventory()).toList();
	}

	/** Waits. Clicks the first matching item in the open menu, the way you press a button in one. False if there is none. */
	public boolean clickItem(Predicate<ItemStack> matches) {
		takeControls();
		LocalPlayer player = getPlayer();
		for (Slot slot : menuSlots()) {
			if (slot.getItem().isEmpty() || !matches.test(slot.getItem())) continue;
			int menu = player.containerMenu.containerId;
			onGame(() -> mc.gameMode.handleContainerInput(menu, slot.index, 0, ContainerInput.PICKUP, player));
			waitTicks(5);
			return true;
		}
		return false;
	}

	/** An item's name and the lines under it, without colors. */
	public List<String> describe(ItemStack stack) {
		List<String> lines = new ArrayList<>();
		lines.add(plain(stack.getHoverName()));
		ItemLore lore = stack.get(DataComponents.LORE);
		if (lore != null) lore.lines().forEach(line -> lines.add(plain(line)));
		return lines;
	}

	/** Waits. Shift-clicks matching stacks out of the open container. Returns how many items moved. */
	public int withdraw(Predicate<ItemStack> matches) {
		return moveAll(matches, false);
	}

	/** Waits. Shift-clicks matching stacks into the open container. Returns how many items moved. */
	public int deposit(Predicate<ItemStack> matches) {
		return moveAll(matches, true);
	}

	private int moveAll(Predicate<ItemStack> matches, boolean mine) {
		takeControls();
		LocalPlayer player = getPlayer();
		if (!isMenuOpen()) throw fail("No chest is open");
		AbstractContainerMenu menu = player.containerMenu;
		int moved = 0;
		for (Slot slot : menu.slots) {
			ItemStack stack = slot.getItem();
			if ((slot.container == player.getInventory()) != mine || stack.isEmpty() || !matches.test(stack)) continue;
			int before = stack.getCount();
			onGame(() -> mc.gameMode.handleContainerInput(menu.containerId, slot.index, 0, ContainerInput.QUICK_MOVE, player));
			waitTicks(3);
			if (player.containerMenu != menu) throw fail("The chest closed while moving items");
			moved += before - slot.getItem().getCount();
		}
		return moved;
	}

	/** Waits. Closes the open container. */
	public void close() {
		takeControls();
		onGame(() -> getPlayer().closeContainer());
		waitTicks(3);
	}

	// ------------------------------------------------------------ walking

	private boolean isOpen(Cell c) {
		BlockPos pos = new BlockPos(c.x(), c.y(), c.z());
		BlockState state = block(pos);
		return state.getCollisionShape(getLevel(), pos).isEmpty() && state.getFluidState().isEmpty();
	}

	private boolean canStand(Cell c) {
		if (!isOpen(c) || !isOpen(c.plus(0, 1, 0))) return false;
		BlockPos below = new BlockPos(c.x(), c.y() - 1, c.z());
		VoxelShape shape = block(below).getCollisionShape(getLevel(), below);
		if (shape.isEmpty()) return false;
		AABB box = shape.bounds();
		return box.maxY > 0.8 && box.maxY <= 1 && box.getXsize() > 0.8 && box.getZsize() > 0.8;
	}

	private static Cell cell(BlockPos pos) {
		return new Cell(pos.getX(), pos.getY(), pos.getZ());
	}

	/** Waits. Finds a route on foot and walks it: up one block, down three. Fails if there is none. */
	public void walkTo(BlockPos pos) {
		Cell goal = cell(pos);
		walk(pos, c -> PathFinder.distance(c, goal), goal::equals);
	}

	/** Waits. Walks until the block is within reach of the player's eyes. */
	public void walkNear(BlockPos pos, double reach) {
		Vec3 target = center(pos);
		LocalPlayer player = getPlayer();
		if (player.getEyePosition().distanceTo(target) <= reach) return;
		double eyeHeight = player.getEyeHeight();
		ToDoubleFunction<Cell> eyes = c -> new Vec3(c.x() + 0.5, c.y() + eyeHeight, c.z() + 0.5).distanceTo(target);
		// Aim for a little closer than asked: the player stops near the middle of a block, not on it.
		walk(pos, c -> Math.max(0, eyes.applyAsDouble(c) - reach), c -> eyes.applyAsDouble(c) <= reach - 0.4);
	}

	private void walk(BlockPos to, ToDoubleFunction<Cell> distance, Predicate<Cell> isGoal) {
		String name = "(" + to.toShortString() + ")";
		for (int attempt = 0; attempt < 4; attempt++) {
			List<Cell> path = new PathFinder(this::canStand, this::isOpen).find(cell(getFeet()), distance, isGoal);
			if (path == null) throw fail("No way to walk to " + name);
			if (follow(path)) return;
		}
		throw fail("Got stuck walking to " + name);
	}

	/** Walks a route. False if the player got stuck or pushed off it. */
	private boolean follow(List<Cell> path) {
		LocalPlayer player = getPlayer();
		int last = path.size() - 1;
		int index = Math.min(1, last);
		int stuck = 0;
		try {
			while (index <= last) {
				Cell step = path.get(index);
				double dx = step.x() + 0.5 - player.getX();
				double dz = step.z() + 0.5 - player.getZ();
				double away = Math.hypot(dx, dz);
				if (away < (index == last ? 0.3 : 0.45) && player.getY() > step.y() - 0.4 && player.getY() < step.y() + 0.6) {
					index++;
					continue;
				}
				if (away > 2.5) return false;

				Cell ahead = path.get(Math.min(index + 2, last));
				if (Math.hypot(ahead.x() + 0.5 - player.getX(), ahead.z() + 0.5 - player.getZ()) > 1) {
					look(() -> new Vec3(ahead.x() + 0.5, ahead.y() + 0.9, ahead.z() + 0.5));
				} else {
					stopLooking();
				}
				Set<Move> keys = Angles.keys(player.getYRot(), Angles.yaw(dx, dz));
				if (step.y() > player.getY() + 0.6 && player.onGround() && away < 1.3) keys.add(Move.JUMP);
				press(keys);
				double x = player.getX();
				double z = player.getZ();
				tick();
				stuck = Math.hypot(player.getX() - x, player.getZ() - z) < 0.02 ? stuck + 1 : 0;
				if (stuck > 30) return false;
			}
			return true;
		} finally {
			release();
		}
	}

	/** Holds exactly these movement keys, and lets go of the others. */
	public void press(Move... keys) {
		Set<Move> held = EnumSet.noneOf(Move.class);
		held.addAll(List.of(keys));
		press(held);
	}

	private void press(Set<Move> keys) {
		takeControls();
		Options options = mc.options;
		set(options.keyUp, keys.contains(Move.FORWARD));
		set(options.keyDown, keys.contains(Move.BACK));
		set(options.keyLeft, keys.contains(Move.LEFT));
		set(options.keyRight, keys.contains(Move.RIGHT));
		set(options.keyJump, keys.contains(Move.JUMP));
		set(options.keyShift, keys.contains(Move.SNEAK));
		set(options.keySprint, keys.contains(Move.SPRINT));
	}

	/** Some keys can be set to "toggle" in Minecraft's options. Those flip on every press and ignore letting go. */
	private static void set(KeyMapping key, boolean down) {
		if (key.isDown() == down) return;
		key.setDown(down);
		if (key.isDown() != down) key.setDown(true);
	}

	/** Lets go of every key. */
	public void release() {
		if (!controls.has(stats)) return;
		press();
		holdAttack(false);
		holdUse(false);
	}
}
