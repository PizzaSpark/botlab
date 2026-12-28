package dev.botlab

import com.google.gson.JsonObject
import dev.botlab.loader.BotLabLoader
import dev.botlab.loader.Runtime
import dev.botlab.loader.RuntimeFactory
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.TitleScreen
import net.minecraft.core.registries.Registries
import net.minecraft.world.Difficulty
import net.minecraft.world.level.GameType
import net.minecraft.world.level.LevelSettings
import net.minecraft.world.level.WorldDataConfiguration
import net.minecraft.world.level.levelgen.WorldOptions
import net.minecraft.world.level.levelgen.presets.WorldPresets
import java.lang.reflect.Modifier
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.StandardOpenOption.CREATE
import java.time.Instant

/** Where the loader starts the reloadable part. */
@Suppress("unused")
class BotLab : RuntimeFactory {
    override fun create(folder: Path, loader: ClassLoader, classes: Set<String>): Runtime {
        val bots = classes.filter { !it.startsWith("dev.botlab.") && '$' !in it }
            .map(loader::loadClass)
            .filter { Bot::class.java.isAssignableFrom(it) && !Modifier.isAbstract(it.modifiers) }
            .map { it.getDeclaredConstructor().newInstance() as Bot }
        return BotLabRuntime(folder, bots.sortedBy { it.name }.associateBy { it.name })
    }
}

class BotLabRuntime(private val folder: Path, private val bots: Map<String, Bot>) : Runtime {
    private class Active(val run: BotRun, val game: Game, val stats: Stats)

    private var active: Active? = null
    private var lastEnd = "nothing has run yet"

    override val running: String? get() = active?.stats?.bot

    override fun handle(command: String, argument: String): String = when (command) {
        "list" -> if (bots.isEmpty()) "No bots found." else "Bots: ${bots.keys.joinToString()}."
        "start" -> start(argument)
        "stop" -> if (active == null) "No bot is running." else stop("stopped")
        "toggle" -> if (active != null) stop("stopped") else start(lastBot)
        "status" -> status()
        "command" -> sendCommand(argument)
        "lab" -> openLab()
        else -> "Unknown action. Use list, start <bot>, stop, status or reload."
    }

    private fun start(name: String): String {
        val bot = bots[name] ?: return "No bot called \"$name\". " + handle("list", "")
        val mc = Minecraft.getInstance()
        if (mc.player == null) return "Join a world first."
        if (active != null) stop("replaced")
        val holder = share.putIfAbsent(LOCK, BotLabLoader.ID)
        if (holder != null && holder != BotLabLoader.ID) {
            val other = FabricLoader.getInstance().getModContainer(holder.toString()).map { it.metadata.name }.orElse(holder.toString())
            return "$other is already doing something; stop it first."
        }
        val stats = Stats(name)
        lateinit var game: Game
        val run = BotRun { with(bot) { game.play() } }
        game = Game(run, stats)
        active = Active(run, game, stats)
        lastBot = name
        return "Started $name."
    }

    private fun stop(reason: String): String {
        val now = active ?: return ""
        now.run.stop(reason)
        return finish(now, reason)
    }

    private fun finish(ended: Active, reason: String): String {
        active = null
        ended.game.stopLooking()
        ended.game.release()
        if (share.get(LOCK) == BotLabLoader.ID) share.remove(LOCK)
        val stats = ended.stats
        lastEnd = "${stats.bot} ended after ${stats.time}: $reason"
        val entry = JsonObject().apply {
            addProperty("bot", stats.bot)
            addProperty("started", Instant.ofEpochMilli(stats.started).toString())
            addProperty("seconds", stats.seconds)
            addProperty("server", Minecraft.getInstance().currentServer?.ip ?: "singleplayer")
            addProperty("ended", reason)
            add("counts", JsonObject().apply { stats.counts.forEach(::addProperty) })
        }
        Files.createDirectories(folder)
        Files.writeString(folder.resolve("runs.jsonl"), "$entry\n", CREATE, APPEND)
        return "${stats.bot} ended after ${stats.time}: $reason"
    }

    override fun onTick() {
        val now = active ?: return
        if (Minecraft.getInstance().player?.isAlive == false) {
            BotLabLoader.say(stop("died"))
            return
        }
        now.run.step()
        val result = now.run.result ?: return
        val error = result.exceptionOrNull()
        if (error != null && error !is BotFailed) BotLabLoader.log.error("Bot {} crashed", now.stats.bot, error)
        BotLabLoader.say(finish(now, if (error == null) "finished" else if (error is BotFailed) error.message!! else "crashed: $error"))
    }

    override fun onFrame() {
        if (Minecraft.getInstance().player != null) active?.game?.onFrame()
    }

    override fun onHud(graphics: GuiGraphicsExtractor) {
        active?.let { Overlay.draw(graphics, it.stats) }
    }

    /** Kept in the run log, because on a server this is where a kick or ban message shows up. */
    override fun onDisconnect(reason: String?) {
        if (active != null) BotLabLoader.log.info(stop("disconnected: ${reason ?: "left the world"}"))
    }

    override fun shutdown(reason: String) {
        if (active != null) stop(reason)
    }

    private fun status(): String {
        val stats = active?.stats ?: return "No bot is running; $lastEnd"
        return "${stats.bot} for ${stats.time}: ${stats.status}. " + stats.counts.entries.joinToString { "${it.key} ${it.value}" }
    }

    /** For setting up test worlds. Singleplayer only, so nothing outside the game can type on a server. */
    private fun sendCommand(command: String): String {
        val mc = Minecraft.getInstance()
        if (mc.singleplayerServer == null) return "Only works in singleplayer."
        mc.player!!.connection.sendCommand(command)
        return "Sent."
    }

    /** Opens a flat singleplayer world with cheats on, for trying bots out. */
    private fun openLab(): String {
        val mc = Minecraft.getInstance()
        if (mc.level != null) return "Leave this world first."
        if (mc.levelSource.levelExists(LAB)) {
            mc.createWorldOpenFlows().openWorld(LAB) {}
            return "Opening the lab world."
        }
        val settings = LevelSettings("BotLab", GameType.SURVIVAL, LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false), true, WorldDataConfiguration.DEFAULT)
        mc.createWorldOpenFlows().createFreshLevel(LAB, settings, WorldOptions(1, false, false), { it.lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).value().createWorldDimensions() }, TitleScreen())
        return "Creating the lab world."
    }

    private companion object {
        const val LAB = "botlab"

        /** Shared with our other mods, so only one of them plays at a time. */
        const val LOCK = "pizzaspark:automation"
        val share get() = FabricLoader.getInstance().objectShare!!

        /** In the system properties so it survives a reload. */
        var lastBot: String
            get() = System.getProperty("botlab.lastBot", "")
            set(value) { System.setProperty("botlab.lastBot", value) }
    }
}
