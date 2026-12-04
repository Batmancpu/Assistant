package com.mangoloads.siri

internal data class FridayTimer(
    val id: String,
    val deadlineElapsed: Long,
    val deadlineWall: Long,
    val boot: Int,
    val pausedMillis: Long = 0
) {
    val paused: Boolean get() = pausedMillis > 0
    fun remaining(now: TimerClock): Long = when {
        paused -> pausedMillis
        boot >= 0 && boot == now.boot -> deadlineElapsed - now.elapsed
        else -> deadlineWall - now.wall
    }.coerceIn(0L, TimerLedger.MAX_MILLIS)
}

internal data class TimerClock(val elapsed: Long, val wall: Long, val boot: Int)
enum class TimerChange { PAUSE, RESUME, REPLACE, ADD, SUBTRACT, CANCEL }

internal object TimerLedger {
    const val MAX_TIMERS = 8
    const val MAX_MILLIS = 24L * 60 * 60 * 1000

    fun create(current: List<FridayTimer>, id: String, millis: Long, now: TimerClock): List<FridayTimer>? {
        if (current.size >= MAX_TIMERS || current.any { it.id == id } || millis !in 1..MAX_MILLIS) return null
        return current + running(id, millis, now)
    }

    fun change(current: List<FridayTimer>, id: String, action: TimerChange, amount: Long, now: TimerClock): List<FridayTimer>? {
        val timer = current.singleOrNull { it.id == id } ?: return null
        val remaining = timer.remaining(now)
        if (action == TimerChange.CANCEL) return current.filterNot { it.id == id }
        if (remaining == 0L || amount !in 0..MAX_MILLIS) return null
        val duration = when (action) {
            TimerChange.REPLACE -> amount
            TimerChange.ADD -> remaining + amount
            TimerChange.SUBTRACT -> remaining - amount
            TimerChange.PAUSE -> if (timer.paused) return null else remaining
            TimerChange.RESUME -> if (!timer.paused) return null else remaining
            TimerChange.CANCEL -> return null
        }
        if (duration !in 1..MAX_MILLIS) return null
        val paused = action == TimerChange.PAUSE || (timer.paused && action != TimerChange.RESUME)
        val next = if (paused) timer.copy(pausedMillis = duration) else running(id, duration, now)
        return current.map { if (it.id == id) next else it }
    }

    private fun running(id: String, millis: Long, now: TimerClock) =
        FridayTimer(id, now.elapsed + millis, now.wall + millis, now.boot)
}

internal class TimerContext {
    private var target: String? = null
    private var expires = 0L

    fun select(id: String, now: Long) {
        target = id
        expires = now + 90_000
    }

    fun resolve(now: Long): String? = target.takeIf { now < expires }
    fun clear() { target = null; expires = 0 }
}
