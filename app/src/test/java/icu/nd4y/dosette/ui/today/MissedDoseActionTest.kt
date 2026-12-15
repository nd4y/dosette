package icu.nd4y.dosette.ui.today

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import icu.nd4y.dosette.domain.model.MedicationForm
import icu.nd4y.dosette.domain.nag.SnoozeTarget
import icu.nd4y.dosette.ui.theme.DosetteTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
class MissedDoseActionTest {
    @get:Rule val compose = createComposeRule()

    private val dose =
        TodayDose(
            medicationId = "m",
            date = LocalDate.of(2026, 11, 12),
            time = LocalTime.of(23, 50),
            name = "Night medicine",
            strengthText = null,
            amountText = "1",
            instructions = null,
            form = MedicationForm.TABLET,
            colorSeed = 0,
            status = DoseUiStatus.MISSED,
            actedTime = null,
            cabinetId = "travel",
        )
    private val actions = mutableListOf<Pair<TodayDose, IntakeTime>>()
    private val snoozes = mutableListOf<SnoozeTarget>()

    private fun show(
        item: TodayDose,
        readOnly: Boolean = false,
    ) {
        compose.setContent {
            DosetteTheme {
                DoseItem(
                    dose = item,
                    readOnly = readOnly,
                    snoozePlaces = emptySet(),
                    onTake = { selected, time -> actions.add(selected to time) },
                    onSkip = {},
                    onSnooze = { _, target -> snoozes.add(target) },
                    onUndo = {},
                    onDeleteOneOff = {},
                )
            }
        }
    }

    private fun assertSplitButton() {
        val take = compose.onNodeWithText("Take").assertHasClickAction().getUnclippedBoundsInRoot()
        val more =
            compose
                .onNodeWithContentDescription("More actions")
                .assertHasClickAction()
                .getUnclippedBoundsInRoot()
        assertThat(take.top).isEqualTo(more.top)
        assertThat(take.bottom).isEqualTo(more.bottom)
        assertThat(more.left - take.right in 0.dp..2.dp).isTrue()
    }

    @Test fun `missed dose takes now with one click without opening the menu`() {
        show(dose)
        assertSplitButton()
        compose.onNodeWithText("Take").performClick()
        compose.onNodeWithText("Undo mark").assertDoesNotExist()
        assertThat(actions).containsExactly(dose to IntakeTime.Now)
    }

    @Test fun `missed dose chevron opens corrections without recording a take`() {
        show(dose)
        compose.onNodeWithContentDescription("More actions").performClick()
        compose.onNodeWithText("Undo mark").assertExists()
        compose.onNodeWithText("Mark as skipped").assertExists()
        assertThat(actions).isEmpty()
        compose.onNodeWithText("Taken on time", substring = true).performClick()
        assertThat(actions).containsExactly(dose to IntakeTime.OnTime)
    }

    @Test fun `pending dose keeps direct take and ringing reminder menu separate`() {
        val pending = dose.copy(status = DoseUiStatus.PENDING, reminderActive = true)
        show(pending)
        assertSplitButton()
        compose.onNodeWithContentDescription("More actions").performClick()
        compose.onNodeWithText("Skip").assertExists()
        compose.onNodeWithText("Snooze for 10 min").performClick()
        assertThat(actions).isEmpty()
        assertThat(snoozes).containsExactly(SnoozeTarget.ForMinutes(10))
        compose.onNodeWithText("Take").performClick()
        assertThat(actions).containsExactly(pending to IntakeTime.Now)
    }

    @Test fun `archived missed dose has a status and no actions`() {
        show(dose.copy(archivedHistory = true))
        compose.onNodeWithText("Archived").assertExists()
        compose.onNodeWithText("missed", substring = true).assertExists()
        compose.onAllNodes(hasClickAction()).assertCountEquals(0)
    }

    @Test fun `future preview stays read only`() {
        show(dose.copy(status = DoseUiStatus.PENDING), readOnly = true)
        compose.onNodeWithText("Take").assertDoesNotExist()
        compose.onNodeWithContentDescription("More actions").assertDoesNotExist()
    }
}
