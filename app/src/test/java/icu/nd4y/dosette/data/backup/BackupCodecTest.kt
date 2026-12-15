package icu.nd4y.dosette.data.backup

import com.google.common.truth.Truth.assertThat
import icu.nd4y.dosette.data.settings.AppLanguage
import icu.nd4y.dosette.data.settings.AppSettings
import icu.nd4y.dosette.data.settings.ThemeMode
import icu.nd4y.dosette.domain.backup.BackupSnapshot
import icu.nd4y.dosette.domain.model.Appointment
import icu.nd4y.dosette.domain.model.Cabinet
import icu.nd4y.dosette.domain.model.CabinetStock
import icu.nd4y.dosette.domain.model.DoseKind
import icu.nd4y.dosette.domain.model.DoseLog
import icu.nd4y.dosette.domain.model.DoseStatus
import icu.nd4y.dosette.domain.model.Medication
import icu.nd4y.dosette.domain.model.MedicationForm
import icu.nd4y.dosette.domain.model.MedicationVariant
import icu.nd4y.dosette.domain.model.Profile
import icu.nd4y.dosette.domain.model.Schedule
import icu.nd4y.dosette.domain.model.ScheduleTime
import icu.nd4y.dosette.domain.model.ScheduleType
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

class BackupCodecTest {
    private val instant = Instant.parse("2026-08-29T08:00:00Z")

    private val fullData =
        BackupData(
            settings =
                AppSettings(
                    activeProfileId = "p1",
                    nagIntervalMin = 5,
                    nagMaxCount = 4,
                    snoozeMin = 15,
                    missedGraceMin = 30,
                    theme = ThemeMode.DARK,
                    dynamicColor = false,
                    language = AppLanguage.RU,
                    lowStockNotifyEnabled = false,
                    onboardingDone = true,
                ),
            cabinets = listOf(Cabinet("main:p1", "p1", null, 0, instant), Cabinet("main:p2", "p2", null, 0, instant)),
            stocks = listOf(CabinetStock("v150", "main:p1", 10.0, instant), CabinetStock("v75", "main:p1", 20.0)),
            cabinetSelections = mapOf("p1" to "main:p1", "p2" to "main:p2"),
            profiles =
                listOf(
                    Profile("p1", "Андрей", 0, null, 0, instant),
                    Profile("p2", "Мама", 2, null, 1, instant),
                ),
            medications =
                listOf(
                    Medication(
                        id = "m1",
                        profileId = "p1",
                        name = "Препарат X",
                        form = MedicationForm.CAPSULE,
                        strengthValue = 150.0,
                        strengthUnit = "мг",
                        instructions = "с едой",
                        colorSeed = 1,
                        iconKey = "capsule",
                        defaultVariantId = "v150",
                        archivedAt = null,
                        createdAt = instant,
                    ),
                    Medication(
                        id = "m2",
                        profileId = "p2",
                        name = "Ибупрофен",
                        form = MedicationForm.TABLET,
                        strengthValue = 400.0,
                        strengthUnit = "мг",
                        instructions = null,
                        colorSeed = 4,
                        iconKey = "tablet",
                        defaultVariantId = null,
                        archivedAt = instant,
                        createdAt = instant,
                    ),
                ),
            variants =
                listOf(
                    MedicationVariant("v150", "m1", null, 150.0, "мг", 0, true, 10.0, 5.0, 30.0, instant),
                    MedicationVariant("v75", "m1", "半", 75.0, "мг", 1, true, 20.0, null, null, null),
                ),
            schedules =
                listOf(
                    Schedule(
                        id = "s1",
                        medicationId = "m1",
                        type = ScheduleType.WEEKDAYS,
                        startDate = LocalDate.parse("2026-05-01"),
                        endDate = LocalDate.parse("2026-12-31"),
                        weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY),
                        intervalDays = null,
                        cycleDaysOn = null,
                        cycleDaysOff = null,
                        defaultDoseAmount = 1.0,
                        remindersEnabled = true,
                        createdAt = instant,
                        times =
                            listOf(
                                ScheduleTime("t1", "s1", LocalTime.of(8, 0), 1.0, 0),
                                ScheduleTime("t2", "s1", LocalTime.of(20, 30), 2.0, 1),
                            ),
                    ),
                    Schedule(
                        id = "s2",
                        medicationId = "m2",
                        type = ScheduleType.AS_NEEDED,
                        startDate = LocalDate.parse("2026-06-01"),
                        endDate = null,
                        weekdays = emptySet(),
                        intervalDays = null,
                        cycleDaysOn = null,
                        cycleDaysOff = null,
                        defaultDoseAmount = 1.0,
                        remindersEnabled = false,
                        createdAt = instant,
                        times = emptyList(),
                    ),
                ),
            doseLogs =
                listOf(
                    DoseLog(
                        id = "d1",
                        profileId = "p1",
                        medicationId = "m1",
                        scheduleId = "s1",
                        kind = DoseKind.SCHEDULED,
                        date = LocalDate.parse("2026-08-28"),
                        time = LocalTime.of(8, 0),
                        scheduledAt = instant,
                        status = DoseStatus.TAKEN,
                        actedAt = instant,
                        amount = 1.0,
                        variantId = "v75",
                        cabinetId = "main:p1",
                        consumedUnits = 2.0,
                        note = "запил водой",
                        updatedAt = instant,
                    ),
                    DoseLog(
                        id = "d2",
                        profileId = "p2",
                        medicationId = "m2",
                        scheduleId = null,
                        kind = DoseKind.PRN,
                        date = LocalDate.parse("2026-08-27"),
                        time = null,
                        scheduledAt = null,
                        status = DoseStatus.TAKEN,
                        actedAt = instant,
                        amount = 1.0,
                        variantId = null,
                        consumedUnits = null,
                        note = null,
                        updatedAt = instant,
                    ),
                ),
            appointments =
                listOf(
                    Appointment(
                        id = "a1",
                        profileId = "p1",
                        title = "Терапевт",
                        doctorName = "Иванова",
                        location = "Поликлиника №3",
                        date = LocalDate.parse("2026-09-02"),
                        time = LocalTime.of(9, 30),
                        notes = "взять карту",
                        reminderOffsetsMin = listOf(1440, 120),
                        createdAt = instant,
                    ),
                ),
        )

    @Test
    fun `full round trip preserves everything`() {
        val yaml = BackupCodec.encode(BackupMapper.toSnapshot(fullData, instant))
        val restored = BackupMapper.fromSnapshot(BackupCodec.decode(yaml))
        assertThat(restored).isEqualTo(fullData)
    }

    @Test
    fun `schema 3 keeps independent cabinets selection archive and intake source`() {
        val data =
            fullData.copy(
                cabinets =
                    listOf(
                        fullData.cabinets.first(),
                        Cabinet("travel", "p1", "Travel", 1, instant, instant),
                        fullData.cabinets.last(),
                    ),
                stocks = fullData.stocks + CabinetStock("v150", "travel", 3.5, instant),
                doseLogs =
                    fullData.doseLogs.map {
                        if (it.variantId !=
                            null
                        ) {
                            it.copy(cabinetId = "travel", cabinetName = "Travel")
                        } else {
                            it
                        }
                    },
            )
        val encoded = BackupCodec.encode(BackupMapper.toSnapshot(data, instant))
        assertThat(BackupMapper.fromSnapshot(BackupCodec.decode(encoded))).isEqualTo(data)
    }

    @Test
    fun `legacy schema 2 imports existing quantities into default cabinets`() {
        val snapshot =
            BackupMapper.toSnapshot(fullData, instant).let { backup ->
                backup.copy(
                    schemaVersion = 2,
                    profiles =
                        backup.profiles.map {
                            it.copy(cabinets = emptyList(), stocks = emptyList(), activeCabinetId = null)
                        },
                )
            }
        val data = BackupMapper.fromSnapshot(snapshot)
        assertThat(data.cabinetSelections).containsEntry("p1", "main:p1")
        assertThat(data.stocks.first { it.variantId == "v150" }.currentStock).isEqualTo(10.0)
    }

    @Test
    fun `a stock ledger without cabinet definitions cannot silently revert to legacy balances`() {
        val snapshot = BackupMapper.toSnapshot(fullData, instant)
        val p1 = snapshot.profiles.first()
        val damaged =
            p1.copy(
                cabinets = emptyList(),
                stocks = p1.stocks + p1.stocks.first().copy(cabinetId = "travel", currentStock = 4.0),
            )
        assertThrows(BackupFormatException::class.java) {
            BackupMapper.fromSnapshot(snapshot.copy(profiles = listOf(damaged) + snapshot.profiles.drop(1)))
        }
    }

    @Test
    fun `a log cannot restore stock into a different medication in the same cabinet`() {
        val other = fullData.medications.first().copy(id = "other", defaultVariantId = null)
        val log = fullData.doseLogs.first().copy(medicationId = other.id, scheduleId = null)
        val damaged = fullData.copy(medications = fullData.medications + other, doseLogs = listOf(log))
        assertThrows(BackupFormatException::class.java) {
            BackupMapper.fromSnapshot(BackupMapper.toSnapshot(damaged, instant))
        }
    }

    @Test
    fun `cross profile stock and foreign selection are rejected before import`() {
        val snapshot = BackupMapper.toSnapshot(fullData, instant)
        val p1 = snapshot.profiles.first()
        val foreignStock = p1.stocks.first().copy(cabinetId = "main:p2")
        assertThrows(BackupFormatException::class.java) {
            BackupMapper.fromSnapshot(
                snapshot.copy(
                    profiles =
                        listOf(p1.copy(stocks = listOf(foreignStock))) + snapshot.profiles.drop(1),
                ),
            )
        }
        assertThrows(BackupFormatException::class.java) {
            BackupMapper.fromSnapshot(
                snapshot.copy(
                    profiles =
                        listOf(p1.copy(activeCabinetId = "main:p2")) + snapshot.profiles.drop(1),
                ),
            )
        }
    }

    @Test
    fun `duplicate and nonfinite stock quantities are rejected`() {
        val snapshot = BackupMapper.toSnapshot(fullData, instant)
        val p1 = snapshot.profiles.first()
        for (stocks in listOf(
            p1.stocks + p1.stocks.first(),
            listOf(p1.stocks.first().copy(currentStock = Double.NaN)),
        )) {
            assertThrows(BackupFormatException::class.java) {
                BackupMapper.fromSnapshot(
                    snapshot.copy(
                        profiles =
                            listOf(p1.copy(stocks = stocks)) + snapshot.profiles.drop(1),
                    ),
                )
            }
        }
    }

    @Test
    fun `schema three rejects ambiguous projected quantities instead of silently changing inventory`() {
        val snapshot = BackupMapper.toSnapshot(fullData, instant)
        val p1 = snapshot.profiles.first()
        for (stocks in listOf(emptyList(), p1.stocks.map { it.copy(currentStock = it.currentStock + 1.0) })) {
            assertThrows(BackupFormatException::class.java) {
                BackupMapper.fromSnapshot(
                    snapshot.copy(
                        profiles =
                            listOf(p1.copy(stocks = stocks)) + snapshot.profiles.drop(1),
                    ),
                )
            }
        }
    }

    @Test
    fun `golden v1 fixture parses`() {
        val data = BackupMapper.fromSnapshot(BackupCodec.decode(GOLDEN_V1_YAML))
        assertThat(data.profiles).hasSize(1)
        assertThat(data.medications.single().form).isEqualTo(MedicationForm.DROPS)
        assertThat(
            data.schedules
                .single()
                .times
                .single()
                .time,
        ).isEqualTo(LocalTime.of(9, 0))
        assertThat(data.settings.language).isEqualTo(AppLanguage.RU)
        assertThat(data.settings.onboardingDone).isTrue()
    }

    @Test
    fun `garbage is rejected`() {
        assertThrows(BackupFormatException::class.java) {
            BackupCodec.decode("hello: [broken")
        }
        assertThrows(BackupFormatException::class.java) {
            BackupCodec.decode("just a string, not a backup")
        }
    }

    @Test
    fun `unknown keys are rejected in strict mode`() {
        val yaml = BackupCodec.encode(BackupMapper.toSnapshot(fullData, instant))
        assertThrows(BackupFormatException::class.java) {
            BackupCodec.decode(yaml.replaceFirst("schema_version:", "surprise: 1\nschema_version:"))
        }
    }

    @Test
    fun `newer schema version is rejected`() {
        val yaml =
            BackupCodec
                .encode(BackupMapper.toSnapshot(fullData, instant))
                .replaceFirst("schema_version: ${BackupSnapshot.CURRENT_SCHEMA_VERSION}", "schema_version: 99")
        assertThrows(BackupFormatException::class.java) {
            BackupMapper.fromSnapshot(BackupCodec.decode(yaml))
        }
    }

    @Test
    fun `unknown enum value is rejected`() {
        val yaml =
            BackupCodec
                .encode(BackupMapper.toSnapshot(fullData, instant))
                .replaceFirst("\"CAPSULE\"", "\"POTION\"")
        assertThrows(BackupFormatException::class.java) {
            BackupMapper.fromSnapshot(BackupCodec.decode(yaml))
        }
    }

    @Test
    fun `dangling default variant is rejected`() {
        val broken =
            fullData.copy(
                medications =
                    fullData.medications.map {
                        if (it.id == "m1") it.copy(defaultVariantId = "ghost") else it
                    },
            )
        val yaml = BackupCodec.encode(BackupMapper.toSnapshot(broken, instant))
        assertThrows(BackupFormatException::class.java) {
            BackupMapper.fromSnapshot(BackupCodec.decode(yaml))
        }
    }

    @Test
    fun `dangling schedule and variant references in logs are tolerated`() {
        // The app deletes replaced same-day versions and dropped package
        // variants while their logs stay: an own export must still import.
        val edited =
            fullData.copy(
                doseLogs =
                    fullData.doseLogs.map {
                        if (it.id == "d1") it.copy(scheduleId = "ghost", variantId = "gone") else it
                    },
            )
        val yaml = BackupCodec.encode(BackupMapper.toSnapshot(edited, instant))

        val restored = BackupMapper.fromSnapshot(BackupCodec.decode(yaml))

        assertThat(restored.doseLogs.first { it.id == "d1" }.scheduleId).isEqualTo("ghost")
    }

    @Test
    fun `broken schedule values are rejected`() {
        val everyZero = fullData.schedules.first().copy(type = ScheduleType.EVERY_N_DAYS, intervalDays = 0)
        val inverted = fullData.schedules.first().copy(endDate = LocalDate.parse("2026-04-30"))
        listOf(everyZero, inverted).forEach { bad ->
            val yaml = BackupCodec.encode(BackupMapper.toSnapshot(fullData.copy(schedules = listOf(bad)), instant))
            assertThrows(BackupFormatException::class.java) {
                BackupMapper.fromSnapshot(BackupCodec.decode(yaml))
            }
        }
    }

    @Test
    fun `settings the engine would choke on are rejected`() {
        val broken = fullData.copy(settings = fullData.settings.copy(missedGraceMin = 0))
        val yaml = BackupCodec.encode(BackupMapper.toSnapshot(broken, instant))
        assertThrows(BackupFormatException::class.java) {
            BackupMapper.fromSnapshot(BackupCodec.decode(yaml))
        }
    }

    @Test
    fun `medication id with a pipe is rejected`() {
        // The id opens every reminder-state key; a pipe would make it unparseable.
        val pipe = "a|b"
        val broken =
            fullData.copy(
                medications = fullData.medications.map { if (it.id == "m2") it.copy(id = pipe) else it },
                schedules =
                    fullData.schedules.map {
                        if (it.medicationId ==
                            "m2"
                        ) {
                            it.copy(medicationId = pipe)
                        } else {
                            it
                        }
                    },
                doseLogs =
                    fullData.doseLogs.map {
                        if (it.medicationId == "m2") {
                            it.copy(
                                medicationId = pipe,
                            )
                        } else {
                            it
                        }
                    },
            )
        val yaml = BackupCodec.encode(BackupMapper.toSnapshot(broken, instant))
        assertThrows(BackupFormatException::class.java) {
            BackupMapper.fromSnapshot(BackupCodec.decode(yaml))
        }
    }

    @Test
    fun `active profile pointing nowhere is rejected`() {
        val broken = fullData.copy(settings = fullData.settings.copy(activeProfileId = "ghost"))
        val yaml = BackupCodec.encode(BackupMapper.toSnapshot(broken, instant))
        assertThrows(BackupFormatException::class.java) {
            BackupMapper.fromSnapshot(BackupCodec.decode(yaml))
        }
    }

    @Test
    fun `scheduled log without a time is rejected`() {
        // A scheduled log needs its wall-clock identity; letting one through
        // would crash every reminder pass after the import.
        val broken =
            fullData.copy(
                doseLogs =
                    fullData.doseLogs.map {
                        if (it.kind == DoseKind.SCHEDULED) it.copy(time = null) else it
                    },
            )
        val yaml = BackupCodec.encode(BackupMapper.toSnapshot(broken, instant))
        assertThrows(BackupFormatException::class.java) {
            BackupMapper.fromSnapshot(BackupCodec.decode(yaml))
        }
    }

    @Test
    fun `a dose log cannot be imported into another family profile`() {
        val broken =
            fullData.copy(
                doseLogs = fullData.doseLogs.map { if (it.id == "d1") it.copy(profileId = "p2") else it },
            )
        assertThrows(BackupFormatException::class.java) {
            BackupMapper.fromSnapshot(BackupMapper.toSnapshot(broken, instant))
        }
    }

    @Test
    fun `duplicate scheduled occurrence facts are rejected even with different ids`() {
        val duplicate = fullData.doseLogs.first().copy(id = "another-log", status = DoseStatus.SKIPPED)
        val broken = fullData.copy(doseLogs = fullData.doseLogs + duplicate)
        assertThrows(BackupFormatException::class.java) {
            BackupMapper.fromSnapshot(BackupMapper.toSnapshot(broken, instant))
        }
    }

    @Test
    fun `duplicate time ids and duplicate dose times are rejected before writing`() {
        val original = fullData.schedules.first()
        val first = original.times.first()
        val badSchedules =
            listOf(
                original.copy(times = original.times + first.copy(time = LocalTime.NOON)),
                original.copy(times = original.times + first.copy(id = "new-time-id")),
            )
        badSchedules.forEach { bad ->
            assertThrows(BackupFormatException::class.java) {
                BackupMapper.fromSnapshot(BackupMapper.toSnapshot(fullData.copy(schedules = listOf(bad)), instant))
            }
        }
    }

    @Test
    fun `nonpositive schema and time rollover are rejected`() {
        val snapshot = BackupMapper.toSnapshot(fullData, instant)
        assertThrows(BackupFormatException::class.java) {
            BackupMapper.fromSnapshot(snapshot.copy(schemaVersion = 0))
        }
        assertThrows(BackupFormatException::class.java) {
            parseTime("24:00", "test.time")
        }
    }

    @Test
    fun `infinite dose and invalid as-needed default amounts are rejected`() {
        val original = fullData.schedules.first()
        val badSchedules =
            listOf(
                original.copy(times = original.times.map { it.copy(doseAmount = Double.POSITIVE_INFINITY) }),
                fullData.schedules.last().copy(defaultDoseAmount = -1.0),
                fullData.schedules.last().copy(defaultDoseAmount = Double.NaN),
            )
        badSchedules.forEach { bad ->
            assertThrows(BackupFormatException::class.java) {
                BackupMapper.fromSnapshot(BackupMapper.toSnapshot(fullData.copy(schedules = listOf(bad)), instant))
            }
        }
    }

    @Test
    fun `invalid stock values and historical consumption are rejected`() {
        val invalidValues = listOf(-1.0, Double.NaN, Double.POSITIVE_INFINITY)
        invalidValues.forEach { value ->
            val invalidStock = fullData.copy(variants = fullData.variants.map { it.copy(currentStock = value) })
            val invalidLog = fullData.copy(doseLogs = fullData.doseLogs.map { it.copy(consumedUnits = value) })
            listOf(invalidStock, invalidLog).forEach { broken ->
                assertThrows(BackupFormatException::class.java) {
                    BackupMapper.fromSnapshot(BackupMapper.toSnapshot(broken, instant))
                }
            }
        }
    }

    @Test
    fun `duplicate schedule ids are rejected with a readable error`() {
        val broken = fullData.copy(schedules = fullData.schedules + fullData.schedules.first())
        val yaml = BackupCodec.encode(BackupMapper.toSnapshot(broken, instant))
        assertThrows(BackupFormatException::class.java) {
            BackupMapper.fromSnapshot(BackupCodec.decode(yaml))
        }
    }

    @Test fun `individual repeat intervals survive YAML while old backups inherit global settings`() {
        val data =
            fullData.copy(
                medications =
                    fullData.medications.mapIndexed { i, med ->
                        med.copy(
                            nagIntervalMin =
                                if (i ==
                                    0
                                ) {
                                    2
                                } else {
                                    0
                                },
                        )
                    },
            )
        val yaml = BackupCodec.encode(BackupMapper.toSnapshot(data, instant))
        val restored = BackupMapper.fromSnapshot(BackupCodec.decode(yaml))
        assertThat(restored.medications.map { it.nagIntervalMin }).containsExactly(2, 0).inOrder()
        val legacy = BackupMapper.fromSnapshot(BackupCodec.decode(GOLDEN_V1_YAML))
        assertThat(legacy.medications.all { it.nagIntervalMin == null }).isTrue()
    }

    @Test fun `invalid medication repeat intervals fail before importing`() {
        val broken = fullData.copy(medications = fullData.medications.map { it.copy(nagIntervalMin = -1) })
        assertThrows(BackupFormatException::class.java) {
            BackupMapper.fromSnapshot(BackupMapper.toSnapshot(broken, instant))
        }
    }
}

private val GOLDEN_V1_YAML =
    """
    schema_version: 1
    exported_at: "2026-08-29T08:00:00Z"
    settings:
      active_profile_id: "p1"
      nag_interval_min: 10
      nag_max_count: 6
      snooze_min: 10
      missed_grace_min: 60
      theme: "SYSTEM"
      dynamic_color: true
      language: "RU"
      low_stock_notify: true
      alarm_clock: true
    profiles:
    - id: "p1"
      name: "Тест"
      color_seed: 3
      avatar_key: null
      sort_order: 0
      created_at: "2026-08-01T00:00:00Z"
      medications:
      - id: "m1"
        name: "Витамин D"
        form: "DROPS"
        strength_value: 2000.0
        strength_unit: "МЕ"
        instructions: null
        color_seed: 3
        icon_key: "drops"
        default_variant_id: null
        archived_at: null
        created_at: "2026-08-01T00:00:00Z"
        variants: []
        schedules:
        - id: "s1"
          type: "FIXED_TIMES"
          start_date: "2026-08-01"
          end_date: null
          weekdays: []
          interval_days: null
          cycle_days_on: null
          cycle_days_off: null
          default_dose_amount: 1.0
          reminders_enabled: true
          created_at: "2026-08-01T00:00:00Z"
          times:
          - id: "t1"
            time: "09:00"
            dose_amount: 1.0
            sort_index: 0
      dose_logs: []
      appointments: []
    """.trimIndent()
