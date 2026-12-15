package icu.nd4y.dosette.wear.tile

import com.google.common.truth.Truth.assertThat
import icu.nd4y.dosette.link.WatchAction
import icu.nd4y.dosette.link.WatchActionKind
import icu.nd4y.dosette.link.WatchDose
import icu.nd4y.dosette.link.WatchDoseStatus
import icu.nd4y.dosette.link.WatchSnapshot
import org.junit.Test
import java.time.LocalDate

class TileModelTest {
    private val today = LocalDate.of(2026, 11, 13)

    @Test fun `offline take and skip clear only their doses while snooze stays on the tile`() {
        val snapshot =
            WatchSnapshot(
                date = today.toString(),
                doses =
                    listOf(
                        WatchDose(
                            "old",
                            "Yesterday",
                            timeMinutes = 1430,
                            status = WatchDoseStatus.MISSED,
                            carryover = true,
                        ),
                        WatchDose("a", "A", timeMinutes = 10, status = WatchDoseStatus.PENDING),
                        WatchDose("b", "B", timeMinutes = 10, status = WatchDoseStatus.PENDING),
                    ),
            )
        val actions =
            listOf(
                WatchAction("1", WatchActionKind.TAKE, doseId = "old", actedAt = 2),
                WatchAction("2", WatchActionKind.SNOOZE, doseId = "old", actedAt = 1),
                WatchAction("3", WatchActionKind.SKIP, doseId = "a", actedAt = 3),
                WatchAction("4", WatchActionKind.SNOOZE, doseId = "b", actedAt = 4),
            )
        val model = tileModel(snapshot, today, actions)
        assertThat(model.remaining).isEqualTo(1)
        assertThat(model.next?.id).isEqualTo("b")
        val last = WatchAction("5", WatchActionKind.TAKE, doseId = "b", actedAt = 5)
        assertThat(tileModel(snapshot, today, actions + last).next).isNull()
    }

    @Test fun `no data and saved old day cannot claim today is complete`() {
        assertThat(tileModel(null, today).hasData).isFalse()
        assertThat(tileModel(WatchSnapshot(date = "2026-11-12"), today).stale).isTrue()
    }

    @Test fun `yesterday pending is first and taken medicine is excluded`() {
        val doses =
            listOf(
                WatchDose("today", "Today", timeMinutes = 10, status = WatchDoseStatus.PENDING),
                WatchDose("old", "Yesterday", timeMinutes = 1430, status = WatchDoseStatus.PENDING, carryover = true),
                WatchDose("taken", "Taken", timeMinutes = 0, status = WatchDoseStatus.TAKEN),
            )
        val model = tileModel(WatchSnapshot(date = today.toString(), doses = doses), today)
        assertThat(model.remaining).isEqualTo(2)
        assertThat(model.next?.id).isEqualTo("old")
        assertThat(model.stale).isFalse()
    }
}
