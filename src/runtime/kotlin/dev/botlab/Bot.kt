package dev.botlab

/**
 * A script. Put a class that implements this in the bots source set (or the botlab/bots folder) and
 * reload. Code in [play] reads top to bottom: calls like `walkTo` pause the bot, not the game.
 */
interface Bot {
    val name: String get() = javaClass.simpleName.removeSuffix("Bot").lowercase()
    val description: String get() = ""

    suspend fun Game.play()
}

/** Thrown inside a bot when it's told to stop. Don't catch it. */
class BotStopped(reason: String) : RuntimeException(reason)

/** Ends the run with a message for the player. */
class BotFailed(message: String) : RuntimeException(message)
