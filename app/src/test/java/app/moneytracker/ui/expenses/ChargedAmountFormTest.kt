package app.moneytracker.ui.expenses

import app.moneytracker.domain.model.Account
import app.moneytracker.domain.model.AccountType
import app.moneytracker.domain.model.CurrencyCode
import app.moneytracker.domain.model.Money
import app.moneytracker.domain.model.RateSnapshot
import app.moneytracker.ui.expenses.edit.AmountInput
import app.moneytracker.ui.expenses.edit.ExpenseForm
import app.moneytracker.ui.expenses.edit.charged
import app.moneytracker.ui.expenses.edit.withAccount
import app.moneytracker.ui.expenses.edit.withCurrency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

/** Поле «Списано со счёта»: покупка в одной валюте, счёт — в другой. */
class ChargedAmountFormTest {
    // 1 EUR = 100 RSD = 100 RUB = 1 USDT
    private val rates = RateSnapshot(BigDecimal("100"), BigDecimal("100"), LocalDate.of(2026, 11, 10), usdtPerEur = BigDecimal.ONE)
    private val bybit = Account(id = 2, name = "Bybit", type = AccountType.CARD, currency = CurrencyCode.USDT, openingDate = LocalDate.of(2026, 1, 1))
    private val cash = Account(id = 1, name = "Наличные", type = AccountType.CASH, currency = CurrencyCode.RSD, openingDate = LocalDate.of(2026, 1, 1))

    /** 1 600 RSD с карты в USDT. */
    private val form = ExpenseForm(
        loaded = true,
        amount = AmountInput.from(Money(160000, CurrencyCode.RSD)),
        currency = CurrencyCode.RSD,
        accountId = 2,
        dateTime = LocalDateTime.of(2026, 11, 10, 12, 0),
    )

    @Test
    fun `no field when the account is in the expense currency`() {
        assertNull(form.charged(CurrencyCode.RSD, rates))
        assertNull(form.charged(null, rates))
    }

    @Test
    fun `empty field shows the estimate by rate and saves nothing`() {
        val c = form.charged(CurrencyCode.USDT, rates)!!
        assertEquals(CurrencyCode.USDT, c.currency)
        assertEquals(Money(1600, CurrencyCode.USDT), c.estimate)
        assertNull(c.amount)
        assertFalse(c.invalid)
    }

    @Test
    fun `typed amount is read in the account currency`() {
        val c = form.copy(accountAmountText = "16,35").charged(CurrencyCode.USDT, rates)!!
        assertEquals(Money(1635, CurrencyCode.USDT), c.amount)
        assertFalse(c.invalid)
    }

    @Test
    fun `garbage and zero are invalid`() {
        assertTrue(form.copy(accountAmountText = "abc").charged(CurrencyCode.USDT, rates)!!.invalid)
        assertTrue(form.copy(accountAmountText = "0").charged(CurrencyCode.USDT, rates)!!.invalid)
    }

    @Test
    fun `no estimate without rates`() {
        assertNull(form.charged(CurrencyCode.USDT, null)!!.estimate)
    }

    @Test
    fun `changing the currency drops the charged amount`() {
        assertEquals("", form.copy(accountAmountText = "16.35").withCurrency(CurrencyCode.EUR).accountAmountText)
    }

    @Test
    fun `choosing another account drops the charged amount and takes its currency`() {
        val f = form.copy(accountAmountText = "16.35").withAccount(cash)
        assertEquals("", f.accountAmountText)
        assertEquals(1L, f.accountId)
        assertEquals(CurrencyCode.RSD, f.currency)
    }

    @Test
    fun `tapping the selected account switches to its currency and hides the field`() {
        val f = form.copy(accountAmountText = "16.35").withAccount(bybit)
        assertEquals(CurrencyCode.USDT, f.currency)
        assertNull(f.charged(bybit.currency, rates))
    }
}
