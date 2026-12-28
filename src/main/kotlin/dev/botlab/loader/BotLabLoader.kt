package dev.botlab.loader

import com.mojang.blaze3d.platform.InputConstants
import com.mojang.brigadier.arguments.StringArgumentType
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback
import net.fabricmc.fabric.api.client.command.v2.ClientCommands
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.KeyMapping
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import org.slf4j.LoggerFactory
import java.nio.file.Path

/**
 * The permanent part of BotLab. It owns the hooks into Minecraft and passes them to the current
 * [Runtime], which can be replaced while the game runs.
 */
object BotLabLoader : ClientModInitializer {
    const val ID = "botlab"
    val log = LoggerFactory.getLogger("BotLab")!!
    val folder: Path = FabricLoader.getInstance().gameDir.resolve("botlab")

    private var runtime: Runtime? = null
    private var generation = 0

    val botRunning: Boolean get() = runtime?.running != null

    override fun onInitializeClient() {
        val category = KeyMapping.Category(Identifier.fromNamespaceAndPath(ID, "main"))
        val toggle = KeyMappingHelper.registerKeyMapping(KeyMapping("key.botlab.toggle", InputConstants.KEY_F8, category))
        val reload = KeyMappingHelper.registerKeyMapping(KeyMapping("key.botlab.reload", InputConstants.KEY_F9, category))

        ClientLifecycleEvents.CLIENT_STARTED.register { log.info(reload()) }
        ClientLifecycleEvents.CLIENT_STOPPING.register { guard("shutdown") { it.shutdown("game closed") } }
        ClientTickEvents.END_CLIENT_TICK.register { mc ->
            while (toggle.consumeClick()) say(command("toggle"))
            while (reload.consumeClick()) say(reload())
            if (mc.player != null && !mc.isPaused) guard("tick") { it.onTick() }
        }
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(ID, "overlay")) { graphics, _ ->
            guard("overlay") { it.onHud(graphics) }
        }
        ClientPlayConnectionEvents.DISCONNECT.register { listener, _ ->
            val reason = listener.connection.disconnectionDetails?.reason()?.string
            guard("disconnect") { it.onDisconnect(reason) }
        }
        ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
            dispatcher.register(
                ClientCommands.literal("bot").then(
                    ClientCommands.argument("action", StringArgumentType.greedyString()).executes { context ->
                        val words = StringArgumentType.getString(context, "action").split(" ", limit = 2)
                        say(command(words[0], words.getOrElse(1) { "" }))
                        1
                    }
                )
            )
        }
        if (System.getProperty("botlab.control") == "true") ControlServer.start()
    }

    fun onFrame() = guard("frame") { it.onFrame() }

    fun command(name: String, argument: String = ""): String {
        if (name == "reload") return reload()
        val current = runtime ?: return "BotLab isn't loaded. Fix the error in the log and reload."
        return try {
            current.handle(name, argument)
        } catch (e: Throwable) {
            log.error("Command {} failed", name, e)
            "$name failed: $e"
        }
    }

    /** Loads a fresh copy of the runtime and bots. If that fails, the old copy keeps running. */
    fun reload(): String {
        val next = try {
            val classes = HashMap<String, ByteArray>()
            val runtimeFolder = System.getProperty("botlab.runtimeDir")
            if (runtimeFolder != null) Generation.readFolder(Path.of(runtimeFolder), classes)
            else Generation.readZip(checkNotNull(javaClass.getResourceAsStream("/botlab-runtime.zip")) { "BotLab's jar is missing its runtime" }, classes)
            Generation.readFolder(System.getProperty("botlab.botsDir")?.let(Path::of) ?: folder.resolve("bots"), classes)
            val loader = Generation(classes, javaClass.classLoader)
            val factory = loader.loadClass(RuntimeFactory.ENTRY).getDeclaredConstructor().newInstance() as RuntimeFactory
            factory.create(folder, loader, loader.names)
        } catch (e: Throwable) {
            log.error("Reload failed", e)
            return "Reload failed, still using the old version: ${e.cause ?: e}"
        }
        val resume = runtime?.running
        guard("shutdown") { it.shutdown("reloaded") }
        runtime = next
        generation++
        val bots = command("list")
        return "Loaded version $generation. $bots" + if (resume != null) " " + command("start", resume) else ""
    }

    fun say(text: String) {
        net.minecraft.client.Minecraft.getInstance().player?.sendSystemMessage(Component.literal("[BotLab] $text"))
    }

    /** A mistake in reloadable code must never crash the game: drop the runtime and wait for a fixed one. */
    private inline fun guard(where: String, call: (Runtime) -> Unit) {
        val current = runtime ?: return
        try {
            call(current)
        } catch (e: Throwable) {
            log.error("BotLab's runtime failed in {}", where, e)
            runtime = null
            // Still let go of held keys and the shared lock, and log the run.
            try {
                current.shutdown("BotLab error: $e")
            } catch (again: Throwable) {
                log.error("Cleaning up failed too", again)
            }
            say("BotLab stopped after an error ($where): $e. Fix it and reload.")
        }
    }
}
