package dev.botlab

/** What a run has done so far, for the overlay and the run log. */
class Stats(val bot: String, private val clock: () -> Long = System::currentTimeMillis) {
    val started: Long = clock()
    var status: String = "Starting"
    val counts = LinkedHashMap<String, Int>()

    val seconds: Long get() = (clock() - started) / 1000

    fun add(label: String, amount: Int = 1) {
        counts.merge(label, amount, Int::plus)
    }

    /** Per hour, or null until there's enough time to say. */
    fun perHour(label: String): Long? {
        val passed = seconds
        return if (passed < 10) null else (counts[label] ?: 0) * 3600L / passed
    }

    val time: String get() = "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
}
