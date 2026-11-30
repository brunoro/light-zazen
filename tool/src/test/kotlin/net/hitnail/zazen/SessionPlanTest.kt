package net.hitnail.zazen

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SessionPlanTest {
    private fun plan(
        settle: Int = 2,
        zazen: Int = 40,
        skip: Boolean = false,
        alert: AlertMode = AlertMode.Bell,
        startBellMs: Long = 10_000L,
        endBellMs: Long = 5_000L,
    ) = buildSessionPlan(
        settleMinutes = settle,
        zazenMinutes = zazen,
        skipSettle = skip,
        alert = alert,
        startBell = Bell("audio/start.mp3", startBellMs, listOf(255, 128, 64)),
        endBell = Bell("audio/end.mp3", endBellMs, listOf(255)),
    )

    @Test
    fun bellModePlaysStartBellThenZazenThenEndBell() {
        val segments = plan(settle = 1, zazen = 1, startBellMs = 10_000L, endBellMs = 5_000L).segments

        assertEquals(
            listOf(
                Segment(Phase.Settle, Clip.Silence(60_000L)),
                Segment(Phase.Zazen, Clip.Bell(10_000L, "audio/start.mp3"), vibration = listOf(255, 128, 64)),
                Segment(Phase.Zazen, Clip.Silence(50_000L)),
                Segment(Phase.ClosingBell, Clip.Bell(5_000L, "audio/end.mp3"), vibration = listOf(255)),
            ),
            segments,
        )
    }

    @Test
    fun vibrateModeUsesSilentBellSlots() {
        val segments = plan(settle = 1, zazen = 1, alert = AlertMode.Vibrate).segments

        assertEquals(
            listOf(
                Segment(Phase.Settle, Clip.Silence(60_000L)),
                Segment(Phase.Zazen, Clip.Silence(10_000L), vibration = listOf(255, 128, 64)),
                Segment(Phase.Zazen, Clip.Silence(50_000L)),
                Segment(Phase.ClosingBell, Clip.Silence(5_000L), vibration = listOf(255)),
            ),
            segments,
        )
    }

    @Test
    fun skippingSettleStartsAtStartBell() {
        val plan = plan(settle = 2, skip = true)

        assertEquals(2, plan.startIndex)
        assertEquals(plan.zazenIndex, plan.startIndex)
        assertEquals(0, plan(skip = false).startIndex)
    }

    @Test
    fun progressCountsDownWithinPhase() {
        val plan = plan(settle = 2, zazen = 1, startBellMs = 10_000L)

        assertEquals(Progress(Phase.Settle, 120_000L), plan.progressAt(0, 0L))
        assertEquals(Progress(Phase.Settle, 18_000L), plan.progressAt(1, 42_000L))
        assertEquals(Progress(Phase.Zazen, 60_000L), plan.progressAt(plan.zazenIndex, 0L))
        val zazenEnd = plan.segments.indexOfLast { it.phase == Phase.Zazen }
        assertEquals(Progress(Phase.Zazen, 49_000L), plan.progressAt(zazenEnd, 1_000L))
    }

    @Test
    fun zazenPhaseSpansExactlyZazenMinutes() {
        val plan = plan(settle = 2, zazen = 40, startBellMs = 10_000L, endBellMs = 5_000L)

        assertEquals(2_400_000L, plan.segments.filter { it.phase == Phase.Zazen }.sumOf { it.clip.durationMs })
    }

    @Test
    fun startBellLongerThanZazenThrows() {
        assertFailsWith<IllegalArgumentException> {
            plan(settle = 2, zazen = 1, startBellMs = 60_000L)
        }
    }

    @Test
    fun formatClockRoundsUp() {
        assertEquals("40:00", formatClock(2_400_000L))
        assertEquals("1:42", formatClock(101_001L))
        assertEquals("0:01", formatClock(1L))
        assertEquals("0:00", formatClock(0L))
    }
}
