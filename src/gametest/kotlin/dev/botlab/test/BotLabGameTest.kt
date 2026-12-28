package dev.botlab.test

import dev.botlab.loader.BotLabLoader
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.Minecraft
import net.minecraft.world.item.Items

/** Plays the example bot in a real world: walking around a wall, picking up, reloading, stopping. */
class BotLabGameTest : FabricClientGameTest {
    private fun ClientGameTestContext.bot(command: String, argument: String = ""): String =
        computeOnClient<String, RuntimeException> { BotLabLoader.command(command, argument) }

    private fun <T> ClientGameTestContext.client(read: (Minecraft) -> T): T = computeOnClient<T, RuntimeException> { read(it) }

    private fun expect(what: String, ok: Boolean) {
        if (!ok) throw AssertionError(what)
    }

    override fun runTest(ctx: ClientGameTestContext) {
        expect("example bot is found", "collect" in ctx.bot("list"))
        expect("needs a world", ctx.bot("start", "collect") == "Join a world first.")
        val share = FabricLoader.getInstance().objectShare
        val lock = "pizzaspark:automation"

        ctx.worldBuilder().create().use { world ->
            val server = world.server
            ctx.waitTicks(40)
            val at = ctx.client { it.player!!.blockPosition() }
            fun pos(x: Int, y: Int, z: Int) = "${at.x + x} ${at.y + y} ${at.z + z}"
            server.runCommand("gamemode survival @a")
            server.runCommand("kill @e[type=item]")
            // A wall between the player and the items, so it has to find a way round.
            server.runCommand("fill ${pos(-3, 0, 3)} ${pos(3, 2, 3)} stone")
            server.runCommand("summon item ${pos(0, 0, 6)} {Item:{id:\"minecraft:diamond\",count:3}}")
            server.runCommand("summon item ${pos(4, 0, 7)} {Item:{id:\"minecraft:diamond\",count:2}}")
            ctx.waitTicks(30)

            // Another mod is busy: BotLab must not start.
            share.put(lock, "someone-else")
            expect("respects the shared lock", "already doing something" in ctx.bot("start", "collect"))
            share.remove(lock)

            expect("starts", ctx.bot("start", "collect") == "Started collect.")
            expect("takes the lock", share.get(lock) == "botlab")
            ctx.waitTicks(15)
            ctx.takeScreenshot("botlab-1-walking")
            val reloaded = ctx.bot("reload")
            expect("reload keeps the bot going: $reloaded", reloaded.endsWith("Started collect."))
            ctx.waitFor({ BotLabLoader.botRunning.not() }, 400)
            expect("picked everything up", ctx.client { it.player!!.inventory.countItem(Items.DIAMOND) } == 5)
            expect("releases the lock", share.get(lock) == null)
            expect("lets go of the keys", ctx.client { mc -> listOf(mc.options.keyUp, mc.options.keyLeft, mc.options.keyRight, mc.options.keyDown).none { it.isDown } })

            // Walled in: says so and stops, instead of walking into the wall forever.
            server.runCommand("tp @a ${pos(0, 0, 0)}")
            server.runCommand("fill ${pos(-1, 0, -1)} ${pos(1, 2, 1)} stone outline")
            server.runCommand("fill ${pos(0, 0, 0)} ${pos(0, 2, 0)} air")
            server.runCommand("summon item ${pos(5, 0, 0)} {Item:{id:\"minecraft:diamond\"}}")
            ctx.waitTicks(20)
            ctx.bot("start", "collect")
            ctx.waitTicks(20)
            val status = ctx.bot("status")
            expect("gives up when walled in: $status", "No way to walk" in status)
        }
    }
}
