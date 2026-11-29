package icu.nd4y.dosette.ui.cabinet

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import icu.nd4y.dosette.data.repository.CabinetState
import icu.nd4y.dosette.domain.model.Cabinet
import icu.nd4y.dosette.ui.theme.DosetteTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w411dp-h914dp")
class CabinetPickerTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `one active cabinet keeps management available and restoring another enables switching`() {
        val main = Cabinet("main:p1", "p1", null, 0, Instant.EPOCH)
        val travel = Cabinet("travel", "p1", "Travel", 1, Instant.EPOCH, archivedAt = Instant.EPOCH)
        var state by mutableStateOf(CabinetState(listOf(main), main.id))
        compose.setContent {
            DosetteTheme(dynamicColor = false) {
                CabinetPickerContent(
                    state = state,
                    error = false,
                    onSelect = { state = state.copy(selectedId = it) },
                    onSaveName = { _, _ -> },
                    onArchive = {},
                    onRestore = { id ->
                        val restored = state.cabinets.map { if (it.id == id) it.copy(archivedAt = null) else it }
                        state = state.copy(cabinets = restored)
                    },
                    onDismissError = {},
                )
            }
        }

        compose.onNodeWithText("Stock:", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Manage cabinets").performClick()
        compose.onNodeWithText("Add cabinet").assertIsDisplayed()
        compose.onNodeWithText("Done").performClick()

        compose.runOnIdle { state = state.copy(cabinets = listOf(main, travel)) }
        compose.onNodeWithText("Stock:", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Manage cabinets").performClick()
        compose.onNodeWithText("Restore").performClick()
        compose.onNodeWithText("Done").performClick()

        compose.onNodeWithText("Stock: Main ▾").performClick()
        compose.onNodeWithText("Travel").performClick()
        compose.onNodeWithText("Stock: Travel ▾").performClick()
        compose.onNodeWithText("Main").assertIsDisplayed()
        compose.runOnIdle { state = CabinetState(listOf(main, travel), main.id) }
        compose.onNodeWithText("Main").assertDoesNotExist()
        compose.onNodeWithText("Stock:", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Manage cabinets").assertIsDisplayed()
    }
}
