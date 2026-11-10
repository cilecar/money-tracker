package app.moneytracker.domain.usecase

import app.moneytracker.domain.capture.CaptureStatus
import app.moneytracker.domain.capture.GoogleWalletParser
import app.moneytracker.domain.capture.RawNotification
import app.moneytracker.domain.fake.FakeAccountRepository
import app.moneytracker.domain.fake.FakeCaptureRepository
import app.moneytracker.domain.fake.FakeCategoryRepository
import app.moneytracker.domain.fake.FakeExchangeRateRepository
import app.moneytracker.domain.fake.FakeExpenseRepository
import app.moneytracker.domain.fake.FakeSettingsRepository
import app.moneytracker.domain.fake.checkBudgets
import app.moneytracker.domain.model.Account
import app.moneytracker.domain.model.AccountType
import app.moneytracker.domain.model.Category
import app.moneytracker.domain.model.CurrencyCode
import app.moneytracker.domain.model.Money
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class CaptureUseCasesTest {
    private val zone = ZoneId.of("Europe/Belgrade")
    private val now = Instant.parse("2026-10-15T17:00:00Z")
    private val clock = Clock.fixed(now, zone)
    private val captures = FakeCaptureRepository()
    private val categories = FakeCategoryRepository(
        listOf(Category(id = 1, name = "Еда", iconKey = "", color = 0), Category(id = 2, name = "Продукты", iconKey = "", color = 0)),
    )
    private val accounts = FakeAccountRepository(
        listOf(
            Account(id = 1, name = "Наличные", type = AccountType.CASH, currency = CurrencyCode.RSD, openingDate = LocalDate.of(2026, 1, 1)),
            Account(id = 2, name = "Bybit", type = AccountType.CARD, currency = CurrencyCode.EUR, openingDate = LocalDate.of(2026, 1, 1), cardSuffix = "1234"),
        ),
    )
    private val expenses = FakeExpenseRepository()
    private val rates = FakeExchangeRateRepository(clock)
    private val suggest = SuggestCaptureUseCase(captures, categories, accounts)
    private val capture = CapturePurchaseUseCase(setOf(GoogleWalletParser()), captures, rates, suggest, clock)
    private val confirm = ConfirmCaptureUseCase(
        captures, suggest, SaveExpenseUseCase(expenses, app.moneytracker.domain.fake.FakeDebtRepository(expenses), rates, FakeSettingsRepository(), checkBudgets(clock, expenses, categories), accounts, clock),
    )

    private fun wallet(text: String = "RSD1,600 with Bybit Mastercard ••1234", key: String = "k1", title: String = "BAKERY", at: Instant = now) =
        RawNotification(GoogleWalletParser.PACKAGE, key, title, text, null, null, at)

    @Test
    fun `purchase goes to pending, not to expenses`() = runTest {
        val result = capture(wallet()) as CaptureResult.Captured
        assertEquals(CaptureStatus.PENDING, result.purchase.status)
        assertEquals(Money(1600_00, CurrencyCode.RSD), result.purchase.amount)
        // Счёт найден по цифрам карты, правила для мерчанта ещё нет — только «Изменить».
        assertEquals(2L, result.suggestion.accountId)
        assertNull(result.suggestion.categoryId)
        assertFalse(result.suggestion.canAddDirectly)
        assertTrue(expenses.items.value.isEmpty())
    }

    @Test
    fun `same notification posted twice at once is captured once`() = runTest {
        // Wallet публикует уведомление повторно, сервис обрабатывает оба поста параллельно.
        val results = listOf(async { capture(wallet()) }, async { capture(wallet()) }).awaitAll()
        assertEquals(1, results.count { it is CaptureResult.Captured })
        assertEquals(1, captures.items.value.size)
    }

    @Test
    fun `other apps and non-purchases are ignored`() = runTest {
        assertEquals(CaptureResult.Ignored, capture(wallet().copy(packageName = "com.bybit.app")))
        assertEquals(CaptureResult.Ignored, capture(wallet(text = "View the details", title = "Purchase complete")))
        assertTrue(captures.items.value.isEmpty())
    }

    @Test
    fun `repeated push is a duplicate`() = runTest {
        capture(wallet())
        assertTrue(capture(wallet()) is CaptureResult.Duplicate)
        assertTrue(capture(wallet(key = "k2", at = now.plusSeconds(120))) is CaptureResult.Duplicate)
        assertEquals(1, captures.items.value.size)
    }

    @Test
    fun `confirm creates expense on the card and remembers category for the merchant`() = runTest {
        val first = (capture(wallet()) as CaptureResult.Captured).purchase
        val expenseId = confirm(first.id, categoryId = 2)!!
        val e = expenses.get(expenseId)!!
        assertEquals(Money(1600_00, CurrencyCode.RSD), e.amount)
        assertEquals(2L, e.accountId)
        assertEquals("BAKERY", e.comment)
        assertEquals(first.occurredAt, e.occurredAt)
        assertEquals(CaptureStatus.CONFIRMED, captures.get(first.id)!!.status)
        // Повторное нажатие не создаёт второй расход.
        assertEquals(expenseId, confirm(first.id, categoryId = 2))
        assertEquals(1, expenses.items.value.size)

        // Следующая покупка там же — категория уже известна, можно добавить в один тап.
        val next = capture(wallet(key = "k3", at = now.plusSeconds(3600))) as CaptureResult.Captured
        assertEquals(2L, next.suggestion.categoryId)
        assertTrue(next.suggestion.canAddDirectly)
        assertTrue(confirm(next.purchase.id) != null)
    }

    @Test
    fun `double tap on add creates one expense`() = runTest {
        val p = (capture(wallet()) as CaptureResult.Captured).purchase
        val ids = listOf(async { confirm(p.id, categoryId = 2) }, async { confirm(p.id, categoryId = 2) }).awaitAll()
        assertEquals(1, expenses.items.value.size)
        assertEquals(ids[0], ids[1])
    }

    @Test
    fun `editor save after the purchase was added edits that expense`() = runTest {
        val p = (capture(wallet()) as CaptureResult.Captured).purchase
        // Редактор открыт по «Изменить», а тем временем нажали «Добавить» в уведомлении.
        val added = confirm(p.id, categoryId = 2)!!
        val input = ExpenseInput(amount = p.amount, categoryId = 1, accountId = 2, occurredAt = p.occurredAt, comment = "Пекарня")
        assertEquals(added, confirm.saveEdited(p.id, input))
        assertEquals(1, expenses.items.value.size)
        assertEquals(1L, expenses.get(added)!!.categoryId)
        assertEquals("Пекарня", expenses.get(added)!!.comment)
        assertEquals(1L, captures.rules["bakery"])
    }

    @Test
    fun `editor save and add at the same time create one expense`() = runTest {
        val p = (capture(wallet()) as CaptureResult.Captured).purchase
        val input = ExpenseInput(amount = p.amount, categoryId = 1, accountId = 2, occurredAt = p.occurredAt)
        listOf(async { confirm.saveEdited(p.id, input) }, async { confirm(p.id, categoryId = 2) }).awaitAll()
        assertEquals(1, expenses.items.value.size)
    }

    @Test
    fun `without card match confirm needs an explicit account`() = runTest {
        val p = (capture(wallet(text = "RSD350 with Visa ••1111")) as CaptureResult.Captured).purchase
        assertNull(confirm(p.id, categoryId = 1))
        assertTrue(confirm(p.id, categoryId = 1, accountId = 1) != null)
    }

    @Test
    fun `rule pointing to an archived category is not suggested`() = runTest {
        captures.rules["nicefoods"] = 2
        categories.setArchived(listOf(2), true)
        val r = capture(wallet()) as CaptureResult.Captured
        assertNull(r.suggestion.categoryId)
    }

    @Test
    fun `dismiss after add keeps the purchase confirmed`() = runTest {
        val p = (capture(wallet()) as CaptureResult.Captured).purchase
        val expenseId = confirm(p.id, categoryId = 2)!!
        assertFalse(DismissCaptureUseCase(captures)(p.id))
        assertEquals(CaptureStatus.CONFIRMED, captures.get(p.id)!!.status)
        assertEquals(expenseId, captures.get(p.id)!!.expenseId)
    }

    @Test
    fun `dismiss keeps it out of pending`() = runTest {
        val p = (capture(wallet()) as CaptureResult.Captured).purchase
        DismissCaptureUseCase(captures)(p.id)
        assertEquals(CaptureStatus.DISMISSED, captures.get(p.id)!!.status)
        assertTrue(expenses.items.value.isEmpty())
    }

    /** Покупка в валюте, которую приложение не хранит: сумму в валюте счёта знает только пользователь. */
    @Test
    fun `foreign purchase waits in pending and cannot be added in one tap`() = runTest {
        captures.rules["steam"] = 2
        val r = capture(wallet(text = "\$4.99 with Bybit Mastercard ••1234", title = "Steam")) as CaptureResult.Captured
        assertEquals(app.moneytracker.domain.capture.ForeignAmount("USD", 4_99), r.purchase.foreign)
        // И категория, и счёт известны — но суммы нет.
        assertEquals(2L, r.suggestion.categoryId)
        assertEquals(2L, r.suggestion.accountId)
        assertFalse(r.suggestion.canAddDirectly)
        assertNull(confirm(r.purchase.id))
        assertTrue(expenses.items.value.isEmpty())
        assertEquals(CaptureStatus.PENDING, captures.get(r.purchase.id)!!.status)
    }

    @Test
    fun `editor save confirms a foreign purchase with the typed amount`() = runTest {
        val p = (capture(wallet(text = "\$4.99 with Bybit Mastercard ••1234", title = "Steam")) as CaptureResult.Captured).purchase
        val id = confirm.saveEdited(p.id, ExpenseInput(amount = Money(4_60, CurrencyCode.EUR), categoryId = 1, accountId = 2, occurredAt = p.occurredAt, comment = "Steam · 4.99 USD"))
        assertEquals(Money(4_60, CurrencyCode.EUR), expenses.get(id)!!.amount)
        assertEquals(CaptureStatus.CONFIRMED, captures.get(p.id)!!.status)
        assertEquals(1L, captures.rules["steam"])
    }
}
