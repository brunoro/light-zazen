package net.hitnail.zazen

private const val MINUTE_MS = 60_000L

enum class Phase { Settle, Zazen, ClosingBell }

sealed interface Clip {
    val durationMs: Long

    data class Bell(override val durationMs: Long, val assetPath: String) : Clip
    data class Silence(override val durationMs: Long) : Clip
}

/** One audio queue item. [vibration] marks a bell that also vibrates, with its amplitude envelope. */
data class Segment(val phase: Phase, val clip: Clip, val vibration: List<Int>? = null)

data class Progress(
    val phase: Phase,
    /** Time left in [phase]. */
    val remainingMs: Long,
)

/** A bell asset, its duration, and its vibration amplitude envelope (0–255). */
data class Bell(val assetPath: String, val durationMs: Long, val amplitudes: List<Int>)

/**
 * A whole session as one audio queue, so playback keeps time while the phone
 * is locked. The start bell opens zazen and the countdown begins at it;
 * skipping settle starts the queue at [zazenIndex].
 */
class SessionPlan(
    val segments: List<Segment>,
    val startIndex: Int,
    val zazenMinutes: Int,
) {
    val zazenIndex: Int = segments.indexOfFirst { it.phase == Phase.Zazen }

    fun progressAt(index: Int, positionMs: Long): Progress {
        val segment = segments[index]
        val currentMs = (segment.clip.durationMs - positionMs).coerceIn(0L, segment.clip.durationMs)
        val laterMs = segments.subList(index + 1, segments.size)
            .takeWhile { it.phase == segment.phase }
            .sumOf { it.clip.durationMs }
        return Progress(segment.phase, currentMs + laterMs)
    }
}

fun buildSessionPlan(
    settleMinutes: Int,
    zazenMinutes: Int,
    skipSettle: Boolean,
    alert: AlertMode,
    startBell: Bell,
    endBell: Bell,
): SessionPlan {
    require(startBell.durationMs > 0L) { "Start bell must have a duration" }
    require(endBell.durationMs > 0L) { "End bell must have a duration" }

    fun bell(phase: Phase, bell: Bell): List<Segment> = if (alert.sound) {
        listOf(Segment(phase, Clip.Bell(bell.durationMs, bell.assetPath), vibration = bell.amplitudes))
    } else {
        listOf(Segment(phase, Clip.Silence(bell.durationMs), vibration = bell.amplitudes))
    }

    fun silence(phase: Phase, totalMs: Long): List<Segment> = buildList {
        repeat((totalMs / MINUTE_MS).toInt()) { add(Segment(phase, Clip.Silence(MINUTE_MS))) }
        val remainder = totalMs % MINUTE_MS
        if (remainder > 0L) add(Segment(phase, Clip.Silence(remainder)))
    }

    // The start bell opens zazen, so the countdown begins at it.
    val remainingZazenMs = zazenMinutes * MINUTE_MS - startBell.durationMs
    require(remainingZazenMs > 0L) { "Zazen must be longer than its start bell" }

    val segments = buildList {
        addAll(silence(Phase.Settle, settleMinutes * MINUTE_MS))
        addAll(bell(Phase.Zazen, startBell))
        addAll(silence(Phase.Zazen, remainingZazenMs))
        addAll(bell(Phase.ClosingBell, endBell))
    }
    val plan = SessionPlan(segments, startIndex = 0, zazenMinutes = zazenMinutes)
    return if (skipSettle) SessionPlan(segments, plan.zazenIndex, zazenMinutes) else plan
}

/** `m:ss`, rounding up so `0:00` only shows once time is actually up. */
fun formatClock(ms: Long): String {
    val seconds = (ms.coerceAtLeast(0L) + 999L) / 1_000L
    return "%d:%02d".format(seconds / 60L, seconds % 60L)
}
