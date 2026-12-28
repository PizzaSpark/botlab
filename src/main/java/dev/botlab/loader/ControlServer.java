package dev.botlab.loader;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

/**
 * Lets a tool on this computer drive BotLab: POST /&lt;command&gt; with the argument as the body.
 * Off unless the game starts with -Dbotlab.control=true. Listens on this computer only, and every
 * request needs the token from botlab/control.json, so web pages can't use it.
 */
final class ControlServer {
	private static final String TOKEN_HEADER = "X-BotLab-Token";
	private static final String TOKEN = UUID.randomUUID().toString();

	private ControlServer() {
	}

	static void start() throws IOException, InterruptedException {
		HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/", ControlServer::handle);
		// The server's thread copies "daemon" from the thread that starts it. Without this it keeps the game from closing.
		Thread.ofPlatform().daemon().start(server::start).join();
		Files.createDirectories(BotLabLoader.FOLDER);
		JsonObject info = new JsonObject();
		info.addProperty("port", server.getAddress().getPort());
		info.addProperty("token", TOKEN);
		Files.writeString(BotLabLoader.FOLDER.resolve("control.json"), info.toString());
		BotLabLoader.LOG.info("Control server on port {}", server.getAddress().getPort());
	}

	private static void handle(HttpExchange exchange) throws IOException {
		int code = 200;
		String text;
		if (!TOKEN.equals(exchange.getRequestHeaders().getFirst(TOKEN_HEADER))) {
			code = 403;
			text = "Wrong or missing token";
		} else if (!exchange.getRequestMethod().equals("POST")) {
			code = 405;
			text = "Use POST";
		} else {
			try {
				String argument = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8).trim();
				text = run(exchange.getRequestURI().getPath().replace("/", ""), argument);
			} catch (Exception e) {
				code = 500;
				text = e.toString();
			}
		}
		byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("Content-Type", "text/plain; charset=utf-8");
		exchange.sendResponseHeaders(code, bytes.length);
		try (OutputStream body = exchange.getResponseBody()) {
			body.write(bytes);
		}
	}

	private static String run(String command, String argument) throws Exception {
		Minecraft mc = Minecraft.getInstance();
		CompletableFuture<String> done = new CompletableFuture<>();
		if (command.equals("screenshot")) {
			mc.execute(() -> Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), image -> {
				try (image) {
					Path file = BotLabLoader.FOLDER.resolve("screen.png");
					image.writeToFile(file);
					done.complete(file.toAbsolutePath().toString());
				} catch (IOException e) {
					done.completeExceptionally(e);
				}
			}));
		} else {
			mc.execute(() -> done.complete(BotLabLoader.command(command, argument)));
		}
		return done.get(20, TimeUnit.SECONDS);
	}
}
