package icu.nd4y.dosette.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.google.common.truth.Truth.assertThat
import icu.nd4y.dosette.ui.theme.DosetteTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class DosetteNavigationBarTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Config(sdk = [34], qualifiers = "ru-rRU-w411dp-h914dp")
    fun bottomTabs() {
        composeRule.setContent {
            DosetteTheme(dynamicColor = false) {
                var selected by remember { mutableStateOf(DosetteTab.Today) }
                DosetteNavigationBar(selected) { selected = it }
            }
        }
        val cabinet = composeRule.onNodeWithText("Аптечка")
        val today = composeRule.onNodeWithText("Сегодня").assertIsSelected()
        val more = composeRule.onNodeWithText("Ещё")
        val center = today.getUnclippedBoundsInRoot()
        assertThat(cabinet.getUnclippedBoundsInRoot().right <= center.left).isTrue()
        assertThat(more.getUnclippedBoundsInRoot().left >= center.right).isTrue()
        cabinet.performClick().assertIsSelected()
        more.performClick().assertIsSelected()
        today.performClick().assertIsSelected()
    }
}
