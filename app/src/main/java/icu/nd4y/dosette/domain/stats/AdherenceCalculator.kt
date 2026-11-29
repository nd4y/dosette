package icu.nd4y.dosette.domain.stats

import kotlin.math.roundToInt

/** Counts finalized scheduled doses. Pending doses have no recorded outcome yet. */
object AdherenceCalculator {
    enum class DayStatus {
        /** No scheduled dose has a recorded outcome. */
        NONE,

        /** Every recorded dose was taken. */
        COMPLETE,

        /** Some recorded doses were taken. */
        PARTIAL,

        /** Every recorded dose was deliberately skipped. */
        ALL_SKIPPED,

        /** Every recorded dose was missed. */
        ALL_MISSED,

        /** The day contains both skipped and missed doses, with no intakes. */
        NONE_TAKEN,
    }

    fun total(
        taken: Int,
        skipped: Int,
        missed: Int,
    ): Long {
        require(taken >= 0 && skipped >= 0 && missed >= 0) { "negative counts" }
        return taken.toLong() + skipped + missed
    }

    /** Rounded share of recorded doses that were taken, or null for an empty history. */
    fun percent(
        taken: Int,
        skipped: Int,
        missed: Int,
    ): Int? {
        val denominator = total(taken, skipped, missed)
        if (denominator == 0L) return null
        return (taken * 100.0 / denominator).roundToInt()
    }

    fun dayStatus(
        taken: Int,
        skipped: Int,
        missed: Int,
    ): DayStatus {
        require(taken >= 0 && skipped >= 0 && missed >= 0) { "negative counts" }
        return when {
            taken > 0 && (skipped > 0 || missed > 0) -> DayStatus.PARTIAL
            taken > 0 -> DayStatus.COMPLETE
            skipped > 0 && missed > 0 -> DayStatus.NONE_TAKEN
            skipped > 0 -> DayStatus.ALL_SKIPPED
            missed > 0 -> DayStatus.ALL_MISSED
            else -> DayStatus.NONE
        }
    }
}
