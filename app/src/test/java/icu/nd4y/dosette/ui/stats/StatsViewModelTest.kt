package icu.nd4y.dosette.ui.stats

import androidx.room.withTransaction
import com.google.common.truth.Truth.assertThat
import icu.nd4y.dosette.data.db.doseLogEntity
import icu.nd4y.dosette.data.db.medicationEntity
import icu.nd4y.dosette.data.db.profileEntity
import icu.nd4y.dosette.data.settings.AppSettings
import icu.nd4y.dosette.testing.MainDispatcherRule
import icu.nd4y.dosette.testing.TestEngine
import icu.nd4y.dosette.testing.clearForTest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class StatsViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var harness: TestEngine
    private lateinit var viewModel: StatsViewModel
    private val today: LocalDate get() = LocalDate.now(harness.clock)

    @Before
    fun setUp() {
        harness = TestEngine(settings = AppSettings(activeProfileId = "p1"))
        viewModel =
            StatsViewModel(
                medicationRepository = harness.medicationRepository,
                doseLogRepository = harness.doseLogRepository,
                settingsRepository = harness.settingsRepository,
                clock = harness.clock,
            )
        runTest {
            harness.db.profileDao().upsert(profileEntity())
            harness.db.medicationDao().upsert(medicationEntity())
            harness.db.medicationDao().upsert(medicationEntity(id = "m2", name = "Vitamin D"))
        }
    }

    @After
    fun tearDown() {
        viewModel.clearForTest()
        harness.close()
    }

    @Test
    fun `143 taken and 7 skipped count toward overall and individual rates`() =
        runTest {
            val logs = harness.db.doseLogDao()
            harness.db.withTransaction {
                repeat(143) { i ->
                    logs.insert(
                        doseLogEntity(
                            id = "taken-$i",
                            date = today.minusDays((i / 5).toLong()),
                            timeMinutes = 480 + i % 5,
                        ),
                    )
                }
                repeat(7) { i ->
                    logs.insert(
                        doseLogEntity(
                            id = "skip-$i",
                            medicationId = if (i < 4) "m1" else "m2",
                            date = today.minusDays(2),
                            timeMinutes = 600 + i,
                            status = "SKIPPED",
                        ),
                    )
                }
                logs.insert(doseLogEntity(id = "prn", date = today, kind = "PRN", timeMinutes = null))
                logs.insert(doseLogEntity(id = "old", date = today.minusDays(30), status = "MISSED"))
            }

            val state = viewModel.uiState.first { !it.loading }
            assertThat(state.taken).isEqualTo(143)
            assertThat(state.skipped).isEqualTo(7)
            assertThat(state.missed).isEqualTo(0)
            assertThat(state.total).isEqualTo(150L)
            assertThat(state.percent).isEqualTo(95)
            assertThat(state.streakDays).isEqualTo(2)
            assertThat(state.meds.map { it.medicationId to it.percent })
                .containsExactly("m1" to 97, "m2" to 0)
                .inOrder()
        }

    @Test
    fun `an empty history has no percentage and a skipped dose changes it to zero`() =
        runTest {
            val empty = viewModel.uiState.first { !it.loading }
            assertThat(empty.total).isEqualTo(0L)
            assertThat(empty.percent).isNull()
            assertThat(empty.meds).isEmpty()

            harness.db.doseLogDao().insert(doseLogEntity(date = today, status = "SKIPPED"))
            val skipped = viewModel.uiState.first { it.skipped == 1 }
            assertThat(skipped.percent).isEqualTo(0)
            assertThat(skipped.meds.single().percent).isEqualTo(0)
            assertThat(skipped.streakDays).isEqualTo(0)
        }
}
