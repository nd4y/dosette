package icu.nd4y.dosette.data.repository

import androidx.room.withTransaction
import icu.nd4y.dosette.data.db.AppDatabase
import icu.nd4y.dosette.data.db.entity.WatchActionReceiptEntity
import icu.nd4y.dosette.domain.inventory.InventoryPolicy
import icu.nd4y.dosette.domain.model.DoseKind
import icu.nd4y.dosette.domain.model.DoseLog
import icu.nd4y.dosette.domain.model.DoseStatus
import icu.nd4y.dosette.domain.model.ScheduleType
import java.time.Clock
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** One recorded as-needed intake, ready to be offered for undo. */
data class PrnIntake(
    val logId: String,
    val medicationName: String,
)

/**
 * Records an as-needed intake: writes the PRN log and lets the repository
 * decrement the default variant's stock. Shared by the Today screen and
 * the home-screen widget.
 */
@Singleton
class PrnRecorder
    @Inject
    constructor(
        private val medicationRepository: MedicationRepository,
        private val doseLogRepository: DoseLogRepository,
        private val clock: Clock,
        private val db: AppDatabase,
    ) {
        /** @return the recorded intake, or null when the medication has no open PRN schedule. */
        suspend fun record(
            medicationId: String,
            actedAt: Instant = clock.instant(),
            logId: String = UUID.randomUUID().toString(),
            deliveryId: String? = null,
            cabinetId: String? = null,
        ): PrnIntake? =
            db.withTransaction {
                val now = clock.instant()
                val intakeAt = actedAt.coerceAtMost(now)
                val date = intakeAt.atZone(clock.zone).toLocalDate()
                val med = medicationRepository.getDetails(medicationId, cabinetId) ?: return@withTransaction null
                val archivedAt = med.medication.archivedAt
                // An offline watch may deliver a genuine pre-archive tap much later.
                if (archivedAt != null && !intakeAt.isBefore(archivedAt)) {
                    // A failed acknowledgement must not revive a stale tap after unarchiving.
                    if (deliveryId != null) {
                        val receipts = db.watchActionReceiptDao()
                        if (!receipts.contains(deliveryId)) receipts.insert(WatchActionReceiptEntity(deliveryId))
                    }
                    return@withTransaction null
                }
                val schedule =
                    med.schedulesActiveOn(date).firstOrNull { it.type == ScheduleType.AS_NEEDED }
                        ?: return@withTransaction null
                val variant = med.defaultVariant
                val amount = schedule.defaultDoseAmount
                val consumed =
                    variant?.let {
                        InventoryPolicy.unitsForDose(amount, med.medication.strengthValue, it.strengthValue)
                    }
                val recorded =
                    doseLogRepository.recordPrn(
                        DoseLog(
                            id = logId,
                            profileId = med.medication.profileId,
                            medicationId = med.medication.id,
                            scheduleId = schedule.id,
                            kind = DoseKind.PRN,
                            date = date,
                            time = null,
                            scheduledAt = null,
                            status = DoseStatus.TAKEN,
                            actedAt = intakeAt,
                            amount = amount,
                            variantId = variant?.takeIf { it.trackingEnabled }?.id,
                            cabinetId = variant?.cabinetId,
                            cabinetName = variant?.cabinetName,
                            consumedUnits = consumed,
                            note = null,
                            updatedAt = now,
                        ),
                        deliveryId = deliveryId,
                    )
                if (recorded) PrnIntake(logId = logId, medicationName = med.medication.name) else null
            }
    }
