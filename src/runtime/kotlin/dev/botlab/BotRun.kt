package dev.botlab

import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.createCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

/** Runs one script on the client thread, one step per game tick. Free of Minecraft code. */
class BotRun(script: suspend BotRun.() -> Unit) {
    private var next: Continuation<Unit>?
    private var stopReason: String? = null

    /** Set once the script has ended, however it ended. */
    var result: Result<Unit>? = null
        private set

    init {
        next = script.createCoroutine(this, Continuation(EmptyCoroutineContext) { result = it })
    }

    /** Called by the script: pause until the next game tick. */
    suspend fun tick() {
        stopReason?.let { throw BotStopped(it) }
        suspendCoroutine { next = it }
        stopReason?.let { throw BotStopped(it) }
    }

    /** Called by the game every tick. */
    fun step() {
        val now = next ?: return
        next = null
        now.resume(Unit)
    }

    /** Unwinds the script right away, so its `finally` blocks run. */
    fun stop(reason: String) {
        if (result != null) return
        stopReason = reason
        step()
        if (result == null) result = Result.failure(BotStopped(reason))
        next = null
    }
}
