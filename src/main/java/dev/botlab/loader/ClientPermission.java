package dev.botlab.loader;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.jspecify.annotations.Nullable;

/**
 * Whether scripts may run here: always in the player's own world, and elsewhere only after the
 * server allowed it (see {@link ServerPermission}). There is deliberately no setting to skip this.
 */
final class ClientPermission {
	static final String NEEDED = "This server hasn't allowed BotLab scripts. They run in your own worlds, and on servers that turn them on.";

	/** The connection that allowed it. A new server, or joining again, is a new connection. */
	@Nullable
	private static ClientPacketListener allowedBy;

	private ClientPermission() {
	}

	static void listen() {
		ClientPlayNetworking.registerGlobalReceiver(ServerPermission.Allow.TYPE,
				(message, context) -> allowedBy = message.allowed() ? context.client().getConnection() : null);
	}

	static boolean isAllowed() {
		Minecraft mc = Minecraft.getInstance();
		return mc.isLocalServer() || (allowedBy != null && allowedBy == mc.getConnection());
	}
}
