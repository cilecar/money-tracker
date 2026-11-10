package app.moneytracker.ui.expenses

import app.moneytracker.domain.capture.CapturedPurchase
import app.moneytracker.domain.capture.ForeignAmount
import app.moneytracker.domain.capture.ParsedPurchase
import app.moneytracker.domain.model.Account
import app.moneytracker.domain.model.AccountType
import app.moneytracker.domain.model.CurrencyCode
import app.moneytracker.domain.model.Money
import app.moneytracker.ui.expenses.edit.AmountInput
import app.moneytracker.ui.expenses.edit.captureForm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Форма расхода из покупки, захваченной в уведомлении. */
class CaptureFormTest {
    private val zone = ZoneId.of("Europe/Belgrade")
    private val at = Instant.parse("2026-11-10T11:30:00Z")
    private val bybit = Account(id = 2, name = "Bybit", type = AccountType.CARD, currency = CurrencyCode.USDT, openingDate = LocalDate.of(2026, 1, 1))

    private fun captured(amount: Money, foreign: ForeignAmount? = null, merchant: String = "BAKERY") =
        CapturedPurchase.from(ParsedPurchase("wallet", amount, merchant, "1234", at, "k", foreign), at)

    @Test
    fun `purchase in a supported currency fills amount and currency`() {
        val f = captureForm(captured(Money(160000, CurrencyCode.RSD)), categoryId = 3, account = bybit, fallbackCurrency = CurrencyCode.EUR, zone = zone)
        assertTrue(f.loaded)
        assertEquals(AmountInput.from(Money(160000, CurrencyCode.RSD)), f.amount)
        assertEquals(CurrencyCode.RSD, f.currency)
        assertEquals(3L, f.categoryId)
        assertEquals(2L, f.accountId)
        assertEquals(LocalDateTime.of(2026, 11, 10, 12, 30), f.dateTime)
        assertEquals("BAKERY", f.comment)
    }

    /** Сумму в USD расходом не сохранить: форма ждёт, сколько списано в валюте счёта, а исходная сумма — в комментарии. */
    @Test
    fun `foreign purchase leaves the amount empty in the account currency`() {
        val f = captureForm(captured(ForeignAmount.PLACEHOLDER, ForeignAmount("USD", 4_99), "Steam"), categoryId = null, account = bybit, fallbackCurrency = CurrencyCode.EUR, zone = zone)
        assertTrue(f.amount.isEmpty)
        assertEquals(CurrencyCode.USDT, f.currency)
        assertEquals("Steam · 4.99 USD", f.comment)
        assertNull(f.categoryId)
    }

    @Test
    fun `foreign purchase without an account uses the input currency`() {
        val f = captureForm(captured(ForeignAmount.PLACEHOLDER, ForeignAmount("HUF", 5000_00)), categoryId = null, account = null, fallbackCurrency = CurrencyCode.EUR, zone = zone)
        assertEquals(CurrencyCode.EUR, f.currency)
        assertNull(f.accountId)
        assertEquals("BAKERY · 5000 HUF", f.comment)
    }
}
