package app.moneytracker.ui.expenses.edit

import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.moneytracker.data.db.AppDatabase
import app.moneytracker.data.db.DatabaseSeeder
import app.moneytracker.data.prefs.SettingsRepositoryImpl
import app.moneytracker.data.rates.RatesApi
import app.moneytracker.data.rates.RemoteRatesDataSource
import app.moneytracker.data.repository.AccountRepositoryImpl
import app.moneytracker.data.repository.BudgetRepositoryImpl
import app.moneytracker.data.repository.CaptureRepositoryImpl
import app.moneytracker.data.repository.CategoryRepositoryImpl
import app.moneytracker.data.repository.DebtRepositoryImpl
import app.moneytracker.data.repository.ExchangeRateRepositoryImpl
import app.moneytracker.data.repository.ExpenseRepositoryImpl
import app.moneytracker.data.repository.PersonRepositoryImpl
import app.moneytracker.data.repository.ReceiptRepositoryImpl
import app.moneytracker.data.repository.RefundRepositoryImpl
import app.moneytracker.domain.model.BudgetLevel
import app.moneytracker.domain.model.BudgetProgress
import app.moneytracker.domain.model.Money
import app.moneytracker.domain.receipt.FetchResult
import app.moneytracker.domain.receipt.ReceiptSource
import app.moneytracker.domain.receipt.ReceiptSyncScheduler
import app.moneytracker.domain.usecase.AttachReceiptUseCase
import app.moneytracker.domain.usecase.BudgetNotifier
import app.moneytracker.domain.usecase.CheckBudgetsUseCase
import app.moneytracker.domain.usecase.ConfirmCaptureUseCase
import app.moneytracker.domain.usecase.IntakeReceiptUseCase
import app.moneytracker.domain.usecase.LoadReceiptUseCase
import app.moneytracker.domain.usecase.ObserveBudgetsUseCase
import app.moneytracker.domain.usecase.PrefillExpenseFromReceiptUseCase
import app.moneytracker.domain.usecase.SaveExpenseUseCase
import app.moneytracker.domain.usecase.SavePersonUseCase
import app.moneytracker.domain.usecase.SuggestCaptureUseCase
import app.moneytracker.ui.testing.ComposeActivityRule
import app.moneytracker.ui.theme.MoneyTrackerTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException
import java.time.Clock

/**
 * Дымовой тест экрана «Новый расход» на настоящей ViewModel и базе в памяти: экран открывается, сумма с цифровой
 * клавиатуры и выбранная категория доходят до сохранения, расход появляется в базе, экран закрывается.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Размер экрана — как у телефона: на экране Robolectric по умолчанию (320×470) форма не помещается.
@Config(qualifiers = "ru-w411dp-h891dp-xxhdpi")
class ExpenseEditScreenUiTest {
    @get:Rule(order = 0) val activity = ComposeActivityRule()
    @get:Rule(order = 1) val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = Clock.systemDefaultZone()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
        .addCallback(DatabaseSeeder(context)).allowMainThreadQueries().build()

    private val expenses = ExpenseRepositoryImpl(db, db.expenseDao())
    private val categories = CategoryRepositoryImpl(db.categoryDao())
    private val accounts = AccountRepositoryImpl(db.accountDao())
    private val debts = DebtRepositoryImpl(db, db.debtDao(), clock)
    private val persons = PersonRepositoryImpl(db.personDao())
    private val captures = CaptureRepositoryImpl(db.captureDao(), clock)
    private val receipts = ReceiptRepositoryImpl(db, db.receiptDao(), clock)
    private val budgets = BudgetRepositoryImpl(db.budgetDao())
    private val settings = SettingsRepositoryImpl(
        PreferenceDataStoreFactory.create(scope = scope) { File(context.filesDir, "ui-test-${System.nanoTime()}.preferences_pb") },
    )
    private val rates = ExchangeRateRepositoryImpl(
        db.exchangeRateDao(),
        RemoteRatesDataSource(object : RatesApi {
            override suspend fun get(url: String): JsonObject = throw IOException("offline")
        }),
        clock,
    )
    private val checkBudgets = CheckBudgetsUseCase(
        ObserveBudgetsUseCase(budgets, expenses, categories, RefundRepositoryImpl(db, db.refundDao()), debts),
        budgets,
        object : BudgetNotifier {
            override fun notify(progress: BudgetProgress, level: BudgetLevel) = Unit
        },
        clock,
    )
    private val saveExpense = SaveExpenseUseCase(expenses, debts, rates, settings, checkBudgets, accounts, clock)
    private val suggest = SuggestCaptureUseCase(captures, categories, accounts)
    private val load = LoadReceiptUseCase(receipts, object : ReceiptSource {
        override suspend fun fetch(url: String): FetchResult = FetchResult.Unavailable
    })
    private val noSync = object : ReceiptSyncScheduler {
        override fun syncReceiptsWhenOnline() = Unit
    }

    private fun viewModel() = ExpenseEditViewModel(
        SavedStateHandle(mapOf("id" to 0L, "captureId" to 0L, "receiptId" to 0L)),
        expenses, categories, accounts, rates, settings, saveExpense, clock, captures, suggest,
        ConfirmCaptureUseCase(captures, suggest, saveExpense), debts, persons, SavePersonUseCase(persons),
        PrefillExpenseFromReceiptUseCase(receipts), AttachReceiptUseCase(receipts), IntakeReceiptUseCase(receipts, load, noSync, clock), receipts,
    )

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
    }

    private fun saved() = runBlocking { db.expenseDao().getAll() }

    /**
     * Ждёт условие, прокручивая главный поток. Сохранение прыгает между фоном (Room, DataStore) и главным потоком,
     * а в Robolectric задачи, пришедшие на главный поток с фона, сами не выполняются — только при idle().
     */
    private fun awaitMain(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    @Test
    fun `new expense - amount and category reach the database and the screen closes`() {
        var closed = false
        val vm = viewModel()
        compose.setContent { MoneyTrackerTheme(dynamicColor = false) { ExpenseEditScreen(onClose = { closed = true }, viewModel = vm) } }
        awaitMain { compose.onAllNodesWithText("Сохранить").fetchSemanticsNodes().isNotEmpty() }

        // Без суммы и категории сохранять нечего.
        compose.onNodeWithText("Сохранить").assertIsNotEnabled()

        listOf("1", "2", "5", "0").forEach { compose.onNodeWithText(it).performClick() }
        compose.onNodeWithText("Еда").performClick()
        awaitMain { vm.state.value?.canSave == true }
        compose.onNodeWithText("Сохранить").assertIsEnabled().performClick()

        awaitMain { closed }
        val expense = saved().single().expense
        val food = runBlocking { categories.getAll(includeArchived = false) }.single { it.defaultKey == "food" }
        assertEquals(1250_00L, expense.amountMinor)
        assertEquals(food.id, expense.categoryId)
        assertTrue(closed)
    }
}
