package icu.nd4y.dosette.wear.tile

import icu.nd4y.dosette.link.WatchAction
import icu.nd4y.dosette.link.WatchActionKind
import icu.nd4y.dosette.link.WatchDose
import icu.nd4y.dosette.link.WatchDoseStatus
import icu.nd4y.dosette.link.WatchSnapshot
import icu.nd4y.dosette.wear.link.latestDoseActions
import java.time.LocalDate

data class TileModel(
    val hasData: Boolean,
    val stale: Boolean,
    val remaining: Int,
    val next: WatchDose?,
)

fun tileModel(
    snapshot: WatchSnapshot?,
    today: LocalDate,
    actions: List<WatchAction> = emptyList(),
): TileModel {
    val queued = actions.latestDoseActions()
    val pending =
        snapshot
            ?.doses
            .orEmpty()
            .filter {
                when (queued[it.id]) {
                    WatchActionKind.TAKE, WatchActionKind.SKIP -> false
                    else -> it.status == WatchDoseStatus.PENDING || it.status == WatchDoseStatus.MISSED
                }
            }.sortedWith(compareBy({ !it.carryover }, { it.timeMinutes }))
    return TileModel(
        snapshot != null,
        snapshot != null && snapshot.date != today.toString(),
        pending.size,
        pending.firstOrNull(),
    )
}
