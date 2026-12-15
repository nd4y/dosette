package icu.nd4y.dosette.reminders

import icu.nd4y.dosette.data.repository.AppointmentRepository
import icu.nd4y.dosette.data.repository.DoseLogRepository
import icu.nd4y.dosette.data.repository.MedicationDetails
import icu.nd4y.dosette.data.repository.MedicationRepository
import icu.nd4y.dosette.data.repository.ProfileRepository
import icu.nd4y.dosette.data.repository.ReminderStateRepository
import icu.nd4y.dosette.data.repository.WatchActionRepository
import icu.nd4y.dosette.data.settings.SettingsRepository
import icu.nd4y.dosette.domain.alarm.AlarmObligations
import icu.nd4y.dosette.domain.alarm.AlarmPlanner
import icu.nd4y.dosette.domain.alarm.AlarmReason
import icu.nd4y.dosette.domain.inventory.InventoryPolicy
import icu.nd4y.dosette.domain.missed.MissedDosePolicy
import icu.nd4y.dosette.domain.model.DoseKind
import icu.nd4y.dosette.domain.model.DoseLog
import icu.nd4y.dosette.domain.model.DoseStatus
import icu.nd4y.dosette.domain.model.OccurrenceKey
import icu.nd4y.dosette.domain.model.PlaceConfig
import icu.nd4y.dosette.domain.model.PlaceId
import icu.nd4y.dosette.domain.model.ReminderPhase
import icu.nd4y.dosette.domain.model.ReminderState
import icu.nd4y.dosette.domain.model.Schedule
import icu.nd4y.dosette.domain.nag.NagEffect
import icu.nd4y.dosette.domain.nag.NagEvent
import icu.nd4y.dosette.domain.nag.NagSettings
import icu.nd4y.dosette.domain.nag.NagStateMachine
import icu.nd4y.dosette.domain.nag.SnoozeTarget
import icu.nd4y.dosette.domain.schedule.Occurrence
import icu.nd4y.dosette.domain.schedule.OccurrenceGenerator
import icu.nd4y.dosette.reminders.notifications.ReminderNotifier
import icu.nd4y.dosette.reminders.notifications.ReminderPayload
import icu.nd4y.dosette.reminders.places.PlaceMonitor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

enum class UserDoseAction { TAKE, SKIP, SNOOZE }

/**
 * Side-effect orchestrator of the reminder subsystem. Loads the world,
 * feeds events into the pure [NagStateMachine], executes the returned
 * effects and keeps the single [AlarmScheduler] alarm pointed at the
 * next obligation. Every entry point is serialized by a mutex — alarm
 * fires, notification actions and boot recovery never interleave.
 */
@Singleton
class ReminderEngine
    @Inject
    constructor(
        private val medicationRepository: MedicationRepository,
        private val doseLogRepository: DoseLogRepository,
        private val reminderStateRepository: ReminderStateRepository,
        private val appointmentRepository: AppointmentRepository,
        private val settingsRepository: SettingsRepository,
        private val profileRepository: ProfileRepository,
        private val notifier: ReminderNotifier,
        private val alarmScheduler: AlarmScheduler,
        private val placeMonitor: PlaceMonitor,
        private val mirrorRefresher: MirrorRefresher,
        private val watchActions: WatchActionRepository,
        private val clock: Clock,
    ) {
        private val mutex = Mutex()
        private val appointmentReminders = AppointmentReminders(notifier, settingsRepository)

        /** Alarm fired (or app came to foreground): handle everything due, then re-arm. */
        suspend fun processDueEvents(): Unit =
            mutex.withLock {
                processDueLocked()
            }

        /** Take / Skip / Snooze from the notification or the app. */
        suspend fun onUserAction(
            key: OccurrenceKey,
            action: UserDoseAction,
            cabinetId: String? = null,
        ): Unit =
            mutex.withLock {
                val loaded = loadWorld()
                val world = loaded.withSource(medicationRepository, key, cabinetId) ?: return@withLock
                val event =
                    when (action) {
                        UserDoseAction.TAKE -> {
                            NagEvent.Take()
                        }

                        UserDoseAction.SKIP -> {
                            NagEvent.Skip
                        }

                        UserDoseAction.SNOOZE -> {
                            NagEvent.Snooze(SnoozeTarget.ForMinutes(world.settings.snoozeMin))
                        }
                    }
                watchActions.applyLocal(key, clock.instant()) { applyEvent(world, key, event) }
                processDueLocked(loaded)
            }

        /**
         * A queued watch tap is applied once, even after undo or a failed ack.
         * Lock the engine before opening the transaction, as other engine
         * entry points do. Alarm/UI reconciliation is retried after commit.
         */
        suspend fun onWatchAction(
            key: OccurrenceKey,
            action: UserDoseAction,
            actedAt: Instant,
            deliveryId: String,
            cabinetId: String? = null,
        ): Unit =
            mutex.withLock {
                val loaded = loadWorld()
                val source =
                    cabinetId ?: loaded.medicationById[key.medicationId]
                        ?.medication
                        ?.profileId
                        ?.let { "main:$it" }
                val world = loaded.withSource(medicationRepository, key, source) ?: return@withLock
                val intentAt = actedAt.coerceAtMost(clock.instant())
                watchActions.applyOnce(deliveryId, key, intentAt) {
                    val event =
                        when (action) {
                            UserDoseAction.TAKE -> NagEvent.Take(intentAt)
                            UserDoseAction.SKIP -> NagEvent.Skip
                            UserDoseAction.SNOOZE -> NagEvent.Snooze(SnoozeTarget.ForMinutes(world.settings.snoozeMin))
                        }
                    applyEvent(world, key, event)
                }
                processDueLocked(loaded)
            }

        /** Snooze with an explicit target (duration or place) from the app UI. */
        suspend fun snooze(
            key: OccurrenceKey,
            target: SnoozeTarget,
        ): Unit =
            mutex.withLock {
                val world = loadWorld()
                watchActions.applyLocal(key, clock.instant()) { applyEvent(world, key, NagEvent.Snooze(target)) }
                processDueLocked(world)
            }

        /**
         * Take with the intake time the user stated — a late or retroactive
         * mark from the app that should not pretend the dose was taken the
         * moment it was recorded.
         */
        suspend fun takeAt(
            key: OccurrenceKey,
            actedAt: Instant,
            cabinetId: String? = null,
        ): Unit =
            mutex.withLock {
                val loaded = loadWorld()
                val world = loaded.withSource(medicationRepository, key, cabinetId) ?: return@withLock
                watchActions.applyLocal(key, clock.instant()) { applyEvent(world, key, NagEvent.Take(actedAt)) }
                processDueLocked(loaded)
            }

        /**
         * Revert an accidental Take/Skip mark: the stock consumed by the log
         * is returned and the log is deleted, so the occurrence is pending
         * again. The catch-up pass right after decides what that means now —
         * inside the grace window the reminder comes back (audibly), past it
         * the dose is quietly finalized as missed.
         */
        suspend fun undoDose(key: OccurrenceKey): Unit =
            mutex.withLock {
                val log = doseLogRepository.getScheduled(key) ?: return
                watchActions.applyLocal(key, clock.instant()) {
                    medicationRepository.restoreStockOf(log)
                    doseLogRepository.delete(log.id)
                    // Beyond the sweep window no pass would ever finalize the
                    // dose again, so it is quietly missed right here.
                    val today = clock.instant().atZone(clock.zone).toLocalDate()
                    if (key.date.isBefore(today.minusDays(MISSED_SWEEP_DAYS))) {
                        val med = medicationRepository.getDetails(key.medicationId)
                        val occurrence = med?.let { occurrenceFor(it, key) }
                        if (med != null && occurrence != null) {
                            val at = occurrence.instantAt(clock.zone)
                            doseLogRepository.recordScheduledIfAbsent(
                                occurrence.toScheduledLog(
                                    med,
                                    at,
                                    DoseStatus.MISSED,
                                    actedAt = null,
                                    updatedAt = clock.instant(),
                                ),
                            )
                        }
                    }
                }
                processDueLocked()
            }

        /**
         * Delete a one-off dose (a single-day schedule created from the
         * calendar) together with everything it produced: reminder state,
         * notification, logs — with stock returned for a taken one.
         */
        suspend fun deleteOneOffSchedule(
            medicationId: String,
            scheduleId: String,
        ): Unit =
            mutex.withLock {
                val med = medicationRepository.getDetails(medicationId)
                val schedule = med?.schedules?.firstOrNull { it.id == scheduleId }
                if (schedule != null && schedule.oneOff) {
                    val end = schedule.endDate ?: schedule.startDate
                    OccurrenceGenerator
                        .occurrencesInRange(listOf(schedule), schedule.startDate, end)
                        .forEach { occurrence ->
                            if (reminderStateRepository.get(occurrence.key) != null) {
                                reminderStateRepository.delete(occurrence.key)
                                notifier.cancelReminder(occurrence.key)
                            }
                            doseLogRepository.getScheduled(occurrence.key)?.let { log ->
                                medicationRepository.restoreStockOf(log)
                                doseLogRepository.delete(log.id)
                            }
                        }
                    medicationRepository.deleteSchedule(scheduleId)
                }
                processDueLocked()
            }

        /** Geofence fired: wake every reminder waiting for [place]. */
        suspend fun onPlaceReached(place: PlaceId): Unit =
            mutex.withLock {
                val world = loadWorld()
                world.states
                    .filter { it.snoozedUntilPlace == place }
                    .forEach { state -> applyEvent(world, state.occurrenceKey, NagEvent.PlaceReached(place)) }
                processDueLocked(world)
            }

        /** deleteIntent fired: the user swiped the ongoing reminder away. */
        suspend fun onDismissed(key: OccurrenceKey?): Unit =
            mutex.withLock {
                val world = loadWorld()
                if (key != null) applyEvent(world, key, NagEvent.Dismissed)
                notifier.syncReminders(
                    world.stateByKey.values
                        .filter { it.phase == ReminderPhase.ACTIVE }
                        .map { payloadFor(world, it.occurrenceKey) },
                    world.alertKeys,
                )
                // No replan: a dismiss changes nothing about future obligations.
            }

        /** Boot / app update: re-post notifications for persisted states, then catch up. */
        suspend fun reconcile(): Unit =
            mutex.withLock {
                val world = loadWorld()
                world.states
                    .filter { it.phase == ReminderPhase.ACTIVE }
                    .forEach { state ->
                        // Silent restore: any due nag tick right below re-alerts audibly.
                        notifier.stageReminder(payloadFor(world, state.occurrenceKey), alert = false)
                    }
                processDueLocked(world)
            }

        /**
         * Data or settings changed. A full catch-up pass, not just re-arming:
         * an import or edit can introduce occurrences that are already due
         * (inside the grace window) and they must alert immediately — found
         * the hard way on-device, where an import whose times had all passed
         * produced no notifications until the nightly housekeeping tick.
         */
        suspend fun reschedule(): Unit =
            mutex.withLock {
                processDueLocked()
            }

        /** Runs [block] with the engine held still — a data swap must not race a reminder pass. */
        suspend fun <T> exclusive(block: suspend () -> T): T = mutex.withLock { block() }

        // Every action that replaces the single system alarm must first catch up
        // other doses. Otherwise a tap just after midnight can replace the alarm
        // for a dose that is due but whose broadcast has not arrived yet.
        private suspend fun processDueLocked(preloaded: World? = null) {
            val world = preloaded ?: loadWorld()
            val now = clock.instant()
            val slackEnd = now.plus(APPOINTMENT_SLACK)

            handleDueOccurrences(world, now)
            handleStates(world, now)
            appointmentReminders.postDue(world.appointments, world.appointmentSweepMark, now, slackEnd, clock.zone)
            rescheduleLocked(world, now)
        }

        private suspend fun handleDueOccurrences(
            world: World,
            now: Instant,
        ) {
            val zone = clock.zone
            val today = now.atZone(zone).toLocalDate()
            val from = today.minusDays(MISSED_SWEEP_DAYS)
            val logged =
                doseLogRepository
                    .getScheduledInRange(from, today)
                    .map { OccurrenceKey(it.medicationId, it.date, requireNotNull(it.time)) }
                    .toSet()

            // Archived medications are swept too: their history up to the
            // archive date is still shown and must not stay pending forever.
            for (med in world.allMedications) {
                val archivedOn =
                    med.medication.archivedAt
                        ?.atZone(zone)
                        ?.toLocalDate()
                val alerting = med.schedules.filter { it.remindersEnabled }.mapTo(HashSet()) { it.id }
                // A slot the plan did not have when its time came (a version
                // inserted after it) is neither alerted nor finalized as missed.
                val occurrences = OccurrenceGenerator.plannedOccurrencesInRange(med.schedules, from, today, zone)
                for (occurrence in occurrences) {
                    // From the archive date on there is no plan at all.
                    val overArchive = archivedOn != null && !occurrence.date.isBefore(archivedOn)
                    val instant = occurrence.instantAt(zone)
                    val actionable =
                        !overArchive &&
                            !instant.isAfter(now) &&
                            occurrence.key !in logged &&
                            !world.stateByKey.containsKey(occurrence.key)
                    if (!actionable) continue

                    if (MissedDosePolicy.isMissed(instant, now, world.settings.missedGraceMin)) {
                        // Quiet finalization whether or not this version alerts:
                        // an unmarked dose must not stay pending forever.
                        doseLogRepository.recordScheduledIfAbsent(
                            occurrence.toScheduledLog(
                                med,
                                instant,
                                DoseStatus.MISSED,
                                actedAt = null,
                                updatedAt = clock.instant(),
                            ),
                        )
                    } else if (archivedOn == null && occurrence.scheduleId in alerting) {
                        applyEvent(
                            world,
                            occurrence.key,
                            NagEvent.OccurrenceDue(
                                key = occurrence.key,
                                medicationId = med.medication.id,
                                profileId = med.medication.profileId,
                                scheduledAt = instant,
                            ),
                        )
                    }
                }
            }
        }

        private suspend fun handleStates(
            world: World,
            now: Instant,
        ) {
            for (state in world.states) {
                val nagSettings = world.settingsFor(state.occurrenceKey)
                // Orphaned state: its medication is gone (profile removal,
                // med deletion, import) or archived, or a schedule edit dropped
                // its slot — cancel it instead of nagging forever (with a raw
                // UUID as the title in the first case).
                val med = world.medicationById[state.occurrenceKey.medicationId]
                if (med == null || occurrenceFor(med, state.occurrenceKey) == null) {
                    reminderStateRepository.delete(state.occurrenceKey)
                    world.stateByKey.remove(state.occurrenceKey)
                    notifier.cancelReminder(state.occurrenceKey)
                    continue
                }
                val graceEnd =
                    state.graceAnchor.plus(Duration.ofMinutes(world.settings.missedGraceMin.toLong()))
                when (state.phase) {
                    ReminderPhase.ACTIVE -> {
                        // The nag-budget guard mirrors AlarmPlanner: once nags
                        // are exhausted the planner stops scheduling ticks, and
                        // a pass triggered by anything else must not deliver
                        // the tick that would finalize the dose early.
                        val tickDue =
                            nagSettings.nagIntervalMin > 0 &&
                                nagSettings.nagAllowed(state.nagCount) &&
                                !state.lastAlertAt
                                    .plus(Duration.ofMinutes(nagSettings.nagIntervalMin.toLong()))
                                    .isAfter(now)
                        when {
                            now.isAfter(graceEnd) -> applyEvent(world, state.occurrenceKey, NagEvent.GraceExpired)
                            tickDue -> applyEvent(world, state.occurrenceKey, NagEvent.NagTick)
                        }
                    }

                    ReminderPhase.SNOOZED -> {
                        handleSnoozedState(world, state, now)
                    }
                }
            }
            syncGeofences(world)
        }

        private suspend fun handleSnoozedState(
            world: World,
            state: ReminderState,
            now: Instant,
        ) {
            val place = state.snoozedUntilPlace
            if (place != null) {
                // No time expiry while waiting for a place; the Wi-Fi check
                // is the fallback for a missed geofence, and a place cleared
                // in settings after the snooze can never signal — reactivate
                // then instead of polling forever.
                val config = world.places[place]?.takeIf { it.isConfigured }
                val ceilingHit = state.snoozedUntil?.isAfter(now) == false
                if (config == null || placeMonitor.isCurrentlyAt(config)) {
                    applyEvent(world, state.occurrenceKey, NagEvent.PlaceReached(place))
                } else if (ceilingHit) {
                    // Waited long enough: back to an audible reminder.
                    applyEvent(world, state.occurrenceKey, NagEvent.SnoozeExpired)
                }
            } else {
                // Grace deliberately does not end a snooze early: waking from
                // one restarts the grace window (NagStateMachine.onSnoozeExpired),
                // so only the expiry itself matters here.
                val snoozeOver = state.snoozedUntil?.isAfter(now) == false
                if (snoozeOver) applyEvent(world, state.occurrenceKey, NagEvent.SnoozeExpired)
            }
        }

        /** Keep geofences registered for exactly the places reminders wait on. */
        private fun syncGeofences(world: World) {
            val waiting =
                world.stateByKey.values
                    .mapNotNull { it.snoozedUntilPlace }
                    .toSet()
                    .mapNotNull { place ->
                        world.places[place]?.takeIf { it.isConfigured }?.let { place to it }
                    }.toMap()
            placeMonitor.syncGeofences(waiting)
        }

        private suspend fun applyEvent(
            world: World,
            key: OccurrenceKey,
            event: NagEvent,
        ) {
            val now = clock.instant()
            val state = world.stateByKey[key] ?: reminderStateRepository.get(key)
            val transition = NagStateMachine.reduce(state, event, now, world.settingsFor(key))

            if (transition.state != null) {
                reminderStateRepository.upsert(transition.state)
                world.stateByKey[key] = transition.state
            } else if (state != null) {
                reminderStateRepository.delete(key)
                world.stateByKey.remove(key)
            }

            val med = world.medicationById[key.medicationId] ?: medicationRepository.getDetails(key.medicationId)
            // The existing log guards the stock effects below: whether this
            // occurrence was already counted as taken decides if a decrement
            // (or a restore before an overwrite) is due.
            val priorLog =
                if (transition.effects.any { it is NagEffect.FinalizeDose || it == NagEffect.DecrementStock }) {
                    doseLogRepository.getScheduled(key)
                } else {
                    null
                }
            val prior = Prior(state, priorLog)
            for (effect in transition.effects) {
                executeEffect(world, key, med, prior, effect)
            }
        }

        private suspend fun executeEffect(
            world: World,
            key: OccurrenceKey,
            med: MedicationDetails?,
            prior: Prior,
            effect: NagEffect,
        ) {
            when (effect) {
                is NagEffect.PostReminder -> {
                    if (effect.alert) world.alertKeys += key
                    notifier.stageReminder(payloadFor(world, key), effect.alert)
                }

                NagEffect.CancelReminder -> {
                    notifier.cancelReminder(key)
                }

                is NagEffect.FinalizeDose -> {
                    if (med != null) finalizeFromEffect(key, med, prior, effect)
                }

                NagEffect.DecrementStock -> {
                    // Already counted as taken: a repeated Take (double tap,
                    // queued broadcast) must not drain the stock again.
                    if (prior.log?.status != DoseStatus.TAKEN) decrementStock(world, med, key)
                }

                NagEffect.PostMissedNotice -> {
                    // No notice for a slot that is no longer planned (or a deleted medication).
                    if (med != null && occurrenceFor(med, key) != null) {
                        notifier.postMissedNotice(key, medicationTitle(med))
                    }
                }

                NagEffect.Reschedule -> {
                    Unit
                } // Batched: the caller re-arms once at the end.
            }
        }

        private suspend fun finalizeFromEffect(
            key: OccurrenceKey,
            med: MedicationDetails,
            prior: Prior,
            effect: NagEffect.FinalizeDose,
        ) {
            val status = effect.status
            // Corrections can target a logged dose even after a schedule edit
            // moved the slot. A stale tap with neither a log nor a slot is ignored.
            if (prior.log?.status == status) return
            // Flipping an already-taken dose away from TAKEN returns the
            // stock its log consumed before the row is overwritten (and its
            // consumed units are lost).
            if (prior.log?.status == DoseStatus.TAKEN) medicationRepository.restoreStockOf(prior.log)
            val scheduledAt =
                prior.state?.scheduledAt ?: key.date
                    .atTime(key.time)
                    .atZone(clock.zone)
                    .toInstant()
            // A stated intake time (a late mark) wins over the moment of the action.
            val actedAt = if (status == DoseStatus.MISSED) null else effect.actedAt ?: clock.instant()
            val now = clock.instant()
            val log =
                prior.log?.copy(
                    status = status,
                    actedAt = actedAt,
                    updatedAt = now,
                    variantId = null,
                    cabinetId = null,
                    cabinetName = null,
                    consumedUnits = null,
                ) ?: occurrenceFor(med, key)?.toScheduledLog(med, scheduledAt, status, actedAt, now) ?: return
            doseLogRepository.finalizeScheduled(log)
        }

        private suspend fun decrementStock(
            world: World,
            med: MedicationDetails?,
            key: OccurrenceKey,
        ) {
            val variant = med?.defaultVariant?.takeIf { it.trackingEnabled }
            // FinalizeDose runs first in the same transaction. Use the recorded
            // amount, never the replacement schedule's amount for the same time.
            val log = doseLogRepository.getScheduled(key)
            if (variant == null || log?.status != DoseStatus.TAKEN) return
            val units =
                InventoryPolicy.unitsForDose(log.amount, med.medication.strengthValue, variant.strengthValue)
            // Before and after come from one transaction: an as-needed take
            // or a recount landing in between must not fake or hide the crossing.
            val change = medicationRepository.consumeStock(variant.id, units, variant.cabinetId) ?: return
            doseLogRepository.finalizeScheduled(
                log.copy(
                    variantId = variant.id,
                    consumedUnits = change.before - change.after,
                    cabinetId = change.cabinetId,
                    cabinetName = variant.cabinetName,
                ),
            )
            if (world.lowStockNotifyEnabled &&
                InventoryPolicy.crossedLowThreshold(change.before, change.after, variant.lowStockThreshold)
            ) {
                notifier.postLowStock(
                    med.medication.id,
                    listOfNotNull(medicationTitle(med), variant.cabinetName).joinToString(" · "),
                    formatUnits(change.after),
                )
            }
        }

        private suspend fun rescheduleLocked(
            world: World,
            sweptAt: Instant,
        ) {
            notifier.syncReminders(
                world.stateByKey.values
                    .filter { it.phase == ReminderPhase.ACTIVE }
                    .map { payloadFor(world, it.occurrenceKey) },
                world.alertKeys,
            )
            val settings = world.settings
            val schedules =
                medicationRepository
                    .getAllActive()
                    .flatMap { it.schedules }
                    .filter { it.remindersEnabled }
            val states = reminderStateRepository.getAll()
            // Plan from the same instant we swept through, including when
            // processing itself crosses a dose time or the date boundary.
            val today = sweptAt.atZone(clock.zone).toLocalDate()
            val appointments = appointmentRepository.getAllFrom(today)
            val plan =
                AlarmPlanner.nextAlarm(
                    sweptAt,
                    clock.zone,
                    AlarmObligations(
                        schedules,
                        states,
                        appointments,
                        world.medicationById.mapValues { (_, med) ->
                            world.settingsFor(OccurrenceKey(med.medication.id, today, java.time.LocalTime.MIDNIGHT))
                        },
                    ),
                    settings,
                )
            // Housekeeping and place polls wake nobody: an exact while-idle
            // alarm serves them and keeps the status-bar icon for real reminders.
            alarmScheduler.scheduleExact(plan.at, alarmClock = world.alarmClock && plan.reason.wakesUser)
            // The day's remaining dose times go to device-protected storage
            // too: a reboot before the first unlock can still ring them.
            alarmScheduler.rememberUpcoming(upcomingDoseInstants(schedules, today, sweptAt, clock.zone))
            // Every mutating entry point ends here, so the widget and the watch stay in step.
            mirrorRefresher.refresh()
        }

        private fun payloadFor(
            world: World,
            key: OccurrenceKey,
        ): ReminderPayload {
            val med = world.medicationById[key.medicationId]
            return ReminderPayload(
                key = key,
                title = med?.let(::medicationTitle) ?: key.medicationId,
                amountText = med?.let { occurrenceFor(it, key)?.amount }?.let(::formatUnits),
                instructions = med?.medication?.instructions,
                cabinetId = med?.defaultVariant?.cabinetId,
                cabinetName = med?.defaultVariant?.cabinetName,
                profileName =
                    if (world.multiProfile) {
                        world.profileNames[med?.medication?.profileId]
                    } else {
                        null
                    },
            )
        }

        private suspend fun loadWorld(): World {
            val settings = settingsRepository.settings.first()
            val allMedications = medicationRepository.getAll()
            val medications = allMedications.filter { !it.medication.isArchived }
            val profiles = profileRepository.getAll()
            val states = reminderStateRepository.getAll()
            val today = clock.instant().atZone(clock.zone).toLocalDate()
            return World(
                settings =
                    NagSettings(
                        nagIntervalMin = settings.nagIntervalMin,
                        nagMaxCount = settings.nagMaxCount,
                        snoozeMin = settings.snoozeMin,
                        missedGraceMin = settings.missedGraceMin,
                    ),
                lowStockNotifyEnabled = settings.lowStockNotifyEnabled,
                alarmClock = settings.alarmClock,
                places = settings.places,
                appointmentSweepMark = settings.lastAppointmentSweepAt,
                medications = medications,
                allMedications = allMedications,
                medicationById = medications.associateBy { it.medication.id },
                stateByKey = states.associateBy { it.occurrenceKey }.toMutableMap(),
                appointments = appointmentRepository.getAllFrom(today),
                profileNames = profiles.associate { it.id to it.name },
                multiProfile = profiles.size > 1,
            )
        }

        /** What was true for the occurrence before this event's effects run. */
        private data class Prior(
            val state: ReminderState?,
            val log: DoseLog?,
        )

        private data class World(
            val settings: NagSettings,
            val lowStockNotifyEnabled: Boolean,
            /** Alarm flavour, see [AlarmScheduler.scheduleExact]. */
            val alarmClock: Boolean,
            val places: Map<PlaceId, PlaceConfig>,
            /** Appointment reminders up to this instant were already posted. */
            val appointmentSweepMark: Instant?,
            val medications: List<MedicationDetails>,
            /** Archived ones too — swept for missed doses, never alerted. */
            val allMedications: List<MedicationDetails>,
            val medicationById: Map<String, MedicationDetails>,
            val stateByKey: MutableMap<OccurrenceKey, ReminderState>,
            val appointments: List<icu.nd4y.dosette.domain.model.Appointment>,
            val profileNames: Map<String, String>,
            val multiProfile: Boolean,
            val alertKeys: MutableSet<OccurrenceKey> = mutableSetOf(),
        ) {
            // Snapshot the live map after the action, as the sweep can remove
            // entries and must not reprocess a dose that was just resolved.
            val states: List<ReminderState> get() = stateByKey.values.toList()

            // Share state changes, but use this cabinet only for the requested
            // action. Remaining reminders use the user's selected cabinet.
            suspend fun withSource(
                repository: MedicationRepository,
                key: OccurrenceKey,
                cabinetId: String?,
            ): World? =
                if (cabinetId == null) {
                    this
                } else {
                    repository.getDetails(key.medicationId, cabinetId)?.let { med ->
                        copy(medicationById = medicationById + (key.medicationId to med))
                    }
                }

            fun settingsFor(key: OccurrenceKey): NagSettings {
                val interval = medicationById[key.medicationId]?.medication?.nagIntervalMin
                return settings.copy(nagIntervalMin = interval ?: settings.nagIntervalMin)
            }
        }

        private companion object {
            val APPOINTMENT_SLACK: Duration = Duration.ofSeconds(30)
            const val MISSED_SWEEP_DAYS = 7L
        }
    }

/** Builds the persisted scheduled intake; the engine supplies its transaction time. */
private fun Occurrence.toScheduledLog(
    med: MedicationDetails,
    scheduledAt: Instant,
    status: DoseStatus,
    actedAt: Instant?,
    updatedAt: Instant,
): DoseLog =
    DoseLog(
        id = UUID.randomUUID().toString(),
        profileId = med.medication.profileId,
        medicationId = med.medication.id,
        scheduleId = scheduleId,
        kind = DoseKind.SCHEDULED,
        date = key.date,
        time = key.time,
        scheduledAt = scheduledAt,
        status = status,
        actedAt = actedAt,
        amount = amount,
        // Filled only after a successful stock change, in the same transaction.
        variantId = null,
        consumedUnits = null,
        note = null,
        updatedAt = updatedAt,
    )

/** Returns the stock a taken dose's log consumed (no-op for other logs). */
private suspend fun MedicationRepository.restoreStockOf(log: DoseLog) {
    if (log.status == DoseStatus.TAKEN && log.variantId != null && log.consumedUnits != null) {
        incrementStock(log.variantId, log.consumedUnits, log.cabinetId ?: "main:" + log.profileId)
    }
}

/** Occurrence matching [key], or null when its schedule no longer produces it. */
private fun occurrenceFor(
    med: MedicationDetails,
    key: OccurrenceKey,
): Occurrence? =
    OccurrenceGenerator
        .occurrencesOn(med.schedules, key.date)
        .firstOrNull { it.time == key.time }

internal fun medicationTitle(med: MedicationDetails): String {
    val strength =
        med.medication.strengthValue?.let { value ->
            "${formatUnits(value)} ${med.medication.strengthUnit.orEmpty()}".trim()
        }
    return listOfNotNull(med.medication.name, strength).joinToString(" ")
}

internal fun formatUnits(value: Double): String =
    if (value ==
        value.toLong().toDouble()
    ) {
        value.toLong().toString()
    } else {
        value.toString()
    }

/** Only alarms that end in a notification deserve the alarm-clock treatment (and its icon). */
private val AlarmReason.wakesUser: Boolean
    get() = this != AlarmReason.HOUSEKEEPING && this != AlarmReason.PLACE_POLL

/** Dose times from now through tomorrow, oldest first, capped so the preference stays small. */
private fun upcomingDoseInstants(
    schedules: List<Schedule>,
    today: LocalDate,
    now: Instant,
    zone: ZoneId,
): List<Instant> =
    OccurrenceGenerator
        .occurrencesInRange(schedules, today, today.plusDays(1))
        .map { it.instantAt(zone) }
        .filter { it.isAfter(now) }
        .sorted()
        .take(UPCOMING_LIMIT)

private const val UPCOMING_LIMIT = 24
