package icu.nd4y.dosette.domain.stats

import java.time.LocalDate

/**
 * Streak semantics:
 * - COMPLETE extends the streak.
 * - NONE (or a day with no data at all) is neutral: nothing was recorded,
 *   so it neither extends nor breaks the run.
 * - Any skipped or missed dose breaks it.
 * - Counting walks backwards from [today] and stops at the earliest recorded
 *   day, so an empty history yields zero instead of an unbounded walk.
 */
object StreakCalculator {
    fun currentStreak(
        days: Map<LocalDate, AdherenceCalculator.DayStatus>,
        today: LocalDate,
    ): Int {
        val earliest = days.keys.minOrNull() ?: return 0
        var streak = 0
        var date = today
        while (date >= earliest) {
            when (days[date]) {
                AdherenceCalculator.DayStatus.COMPLETE -> streak++
                AdherenceCalculator.DayStatus.NONE, null -> Unit
                else -> break
            }
            date = date.minusDays(1)
        }
        return streak
    }
}
