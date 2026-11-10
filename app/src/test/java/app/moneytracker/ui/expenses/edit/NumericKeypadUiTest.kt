package app.moneytracker.ui.expenses.edit

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.moneytracker.ui.testing.ComposeActivityRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Дымовой тест: цифровая клавиатура рисуется, и нажатия доходят до состояния суммы. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "ru")
class NumericKeypadUiTest {
    @get:Rule(order = 0) val activity = ComposeActivityRule()
    @get:Rule(order = 1) val compose = createComposeRule()

    @Test
    fun `typed digits reach the amount`() {
        var amount = AmountInput()
        compose.setContent { MaterialTheme { NumericKeypad(onKey = { amount = amount.press(it) }) } }

        listOf("1", "2", ",", "5").forEach { compose.onNodeWithText(it).performClick() }

        assertEquals(AmountInput("12", "5"), amount)
    }
}
