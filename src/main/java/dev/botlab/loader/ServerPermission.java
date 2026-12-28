package dev.botlab.loader;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * How a server says scripts are allowed: a message on the channel "botlab:allow" holding one byte,
 * 1 for yes and 0 for no. Without it, the player's BotLab won't run scripts there.
 *
 * <p>This class is the server's half, for Fabric servers with BotLab installed. It stays silent
 * until the owner turns it on in config/botlab-server.properties. Any plugin can send the same
 * message instead. The player's half is {@link ClientPermission}.
 */
public final class ServerPermission implements ModInitializer {
	private static final Logger LOG = LoggerFactory.getLogger("BotLab");
	private static final String SETTING = "allow-scripts";

	public record Allow(boolean allowed) implements CustomPacketPayload {
		public static final Type<Allow> TYPE = new Type<>(Identifier.fromNamespaceAndPath("botlab", "allow"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Allow> CODEC =
				StreamCodec.composite(ByteBufCodecs.BOOL, Allow::allowed, Allow::new);

		@Override
		public Type<Allow> type() {
			return TYPE;
		}
	}

	@Override
	public void onInitialize() {
		PayloadTypeRegistry.clientboundPlay().register(Allow.TYPE, Allow.CODEC);
		ServerPlayConnectionEvents.JOIN.register((listener, sender, server) -> {
			if (server.isDedicatedServer() && isAllowed() && ServerPlayNetworking.canSend(listener, Allow.TYPE)) {
				sender.sendPacket(new Allow(true));
			}
		});
	}

	/** Read each time someone joins, so the owner doesn't have to restart the server. */
	private static boolean isAllowed() {
		Path file = FabricLoader.getInstance().getConfigDir().resolve("botlab-server.properties");
		try {
			if (!Files.exists(file)) {
				Files.createDirectories(file.getParent());
				Files.writeString(file, "# Set to true to let players run BotLab scripts on this server. Applies when a player joins.\n" + SETTING + "=false\n");
			}
			Properties settings = new Properties();
			try (Reader reader = Files.newBufferedReader(file)) {
				settings.load(reader);
			}
			return "true".equalsIgnoreCase(settings.getProperty(SETTING, "").trim());
		} catch (IOException | IllegalArgumentException e) {
			LOG.error("Couldn't read {}, so scripts stay off", file, e);
			return false;
		}
	}
}
