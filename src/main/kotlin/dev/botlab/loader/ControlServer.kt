package dev.botlab.loader

import com.google.gson.JsonObject
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import net.minecraft.client.Minecraft
import net.minecraft.client.Screenshot
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Lets a tool on this computer drive BotLab: POST /<command> with the argument as the body.
 * Off unless the game starts with -Dbotlab.control=true. Listens on this computer only, and every
 * request needs the token from botlab/control.json, so web pages can't use it.
 */
internal object ControlServer {
    private const val TOKEN_HEADER = "X-BotLab-Token"
    private val token = UUID.randomUUID().toString()

    fun start() {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/", ::handle)
        // The server's thread copies "daemon" from the thread that starts it. Without this it keeps the game from closing.
        thread(isDaemon = true) { server.start() }.join()
        Files.createDirectories(BotLabLoader.folder)
        val info = JsonObject().apply {
            addProperty("port", server.address.port)
            addProperty("token", token)
        }
        Files.writeString(BotLabLoader.folder.resolve("control.json"), info.toString())
        BotLabLoader.log.info("Control server on port {}", server.address.port)
    }

    private fun handle(exchange: HttpExchange) {
        val (code, text) = when {
            exchange.requestHeaders.getFirst(TOKEN_HEADER) != token -> 403 to "Wrong or missing token"
            exchange.requestMethod != "POST" -> 405 to "Use POST"
            else -> try {
                val argument = exchange.requestBody.readAllBytes().decodeToString().trim()
                200 to run(exchange.requestURI.path.trim('/'), argument)
            } catch (e: Exception) {
                500 to e.toString()
            }
        }
        val bytes = text.toByteArray()
        exchange.responseHeaders.add("Content-Type", "text/plain; charset=utf-8")
        exchange.sendResponseHeaders(code, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private fun run(command: String, argument: String): String {
        val mc = Minecraft.getInstance()
        if (command != "screenshot") return mc.submit<String> { BotLabLoader.command(command, argument) }.get(20, TimeUnit.SECONDS)
        val done = CompletableFuture<String>()
        mc.execute {
            Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget()) { image ->
                image.use {
                    val file = BotLabLoader.folder.resolve("screen.png")
                    it.writeToFile(file)
                    done.complete(file.toAbsolutePath().toString())
                }
            }
        }
        return done.get(20, TimeUnit.SECONDS)
    }
}
