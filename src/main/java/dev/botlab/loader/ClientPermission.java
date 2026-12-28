package dev.botlab.loader;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.metadata.CustomValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.jspecify.annotations.Nullable;

/**
 * Whether scripts may run here: always in the player's own world. Elsewhere it depends on the build.
 * The Modrinth version waits until the server allows it (see {@link ServerPermission}), and has
 * deliberately no setting to skip that. The GitHub version leaves it to the player, but still stops
 * when a server says no.
 */
final class ClientPermission {
	static final String NEEDED = "This server hasn't allowed BotLab scripts. They run in your own worlds, and on servers that turn them on.";

	/** Set when the jar is built: see "edition" in build.gradle. Anything unclear counts as asking. */
	static final boolean ASKS_SERVERS = FabricLoader.getInstance().getModContainer(BotLabLoader.ID)
			.map(mod -> mod.getMetadata().getCustomValue("botlab:asks_servers"))
			.map(value -> value.getType() != CustomValue.CvType.STRING || !value.getAsString().equals("false")).orElse(true);

	/** The connection that answered. A new server, or joining again, is a new connection. */
	@Nullable
	private static ClientPacketListener answeredBy;
	private static boolean answer;

	private ClientPermission() {
	}

	static void listen() {
		ClientPlayNetworking.registerGlobalReceiver(ServerPermission.Allow.TYPE,
				(message, context) -> {
					answeredBy = context.client().getConnection();
					answer = message.allowed();
				});
	}

	static boolean isAllowed() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.isLocalServer()) return true;
		boolean answered = answeredBy != null && answeredBy == mc.getConnection();
		return answered ? answer : !ASKS_SERVERS;
	}
}
