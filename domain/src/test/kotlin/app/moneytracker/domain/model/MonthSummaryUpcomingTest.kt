package app.moneytracker.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

/** «Можно тратить в день» с учётом регулярных платежей, которые ещё спишутся до конца месяца. */
class MonthSummaryUpcomingTest {

    // 1 EUR = 100 RSD = 100 RUB
    private val rates = RateSnapshot(BigDecimal("100"), BigDecimal("100"), LocalDate.of(2026, 11, 1))
    private val november = YearMonth.of(2026, 11)
    private val today = LocalDate.of(2026, 11, 11)

    private fun rsd(minor: Long) = Money(minor, CurrencyCode.RSD)
    private fun at(date: String) = Instant.parse("${date}T12:00:00Z")

    private fun template(amount: Money, frequency: Frequency, start: String, end: String? = null, next: String = start, active: Boolean = true) =
        RecurringExpense.create(amount, categoryId = 1, accountId = 1, frequency = frequency, interval = 1, startDate = LocalDate.parse(start), endDate = end?.let(LocalDate::parse))
            .copy(nextRunDate = LocalDate.parse(next), active = active)

    private fun summary(recurring: List<RecurringExpense>, today: LocalDate = this.today, rates: RateSnapshot? = this.rates) = MonthSummary.of(
        november, today, CurrencyCode.RSD,
        expenses = listOf(Expense.create(rsd(8_430_000), 1, 1, at("2026-11-05"), ZoneOffset.UTC, this.rates, at("2026-11-05"))),
        refunds = emptyList(),
        incomes = listOf(Income.create(rsd(15_000_000), 1, 1, at("2026-11-01"), ZoneOffset.UTC, this.rates, at("2026-11-01"))),
        recurring = recurring,
        rates = rates,
    )

    @Test
    fun `upcoming payment lowers the daily allowance but not the remainder`() {
        val s = summary(listOf(template(rsd(4_000_000), Frequency.MONTHLY, start = "2026-01-25", next = "2026-11-25")))
        assertEquals(rsd(6_570_000), s.remaining)
        assertEquals(rsd(4_000_000), s.upcoming.total)
        // 11..30 ноября — 20 дней; (65 700 − 40 000) / 20 = 1 285.
        assertEquals(rsd(128_500), s.perDay)
        assertFalse(s.shortForUpcoming)
    }

    @Test
    fun `every occurrence until the end of the month counts`() {
        // Среды 11, 18 и 25 ноября; 2 декабря — уже следующий месяц.
        val s = summary(listOf(template(rsd(100_000), Frequency.WEEKLY, start = "2026-11-04", next = "2026-11-11")))
        assertEquals(rsd(300_000), s.upcoming.total)
    }

    @Test
    fun `paused templates and dates after the end date do not count`() {
        val s = summary(
            listOf(
                template(rsd(4_000_000), Frequency.MONTHLY, start = "2026-01-25", next = "2026-11-25", active = false),
                template(rsd(100_000), Frequency.WEEKLY, start = "2026-11-04", end = "2026-11-20", next = "2026-11-11"),
            ),
        )
        assertEquals(rsd(200_000), s.upcoming.total)
    }

    @Test
    fun `payment in another currency is converted at current rates`() {
        val s = summary(listOf(template(Money(1000, CurrencyCode.EUR), Frequency.MONTHLY, start = "2026-01-20", next = "2026-11-20")))
        assertEquals(rsd(100_000), s.upcoming.total)
        assertEquals(0, s.upcoming.withoutRates)
    }

    @Test
    fun `payment in another currency without rates is reported, not summed`() {
        val s = summary(listOf(template(Money(1000, CurrencyCode.EUR), Frequency.MONTHLY, start = "2026-01-20", next = "2026-11-20")), rates = null)
        assertEquals(rsd(0), s.upcoming.total)
        assertEquals(1, s.upcoming.withoutRates)
        assertEquals(1, s.withoutRates)
    }

    @Test
    fun `when upcoming payments exceed the remainder there is nothing to spend per day`() {
        val s = summary(listOf(template(rsd(7_000_000), Frequency.MONTHLY, start = "2026-01-25", next = "2026-11-25")))
        assertNull(s.perDay)
        assertTrue(s.shortForUpcoming)
        assertFalse(s.overspent)
        assertEquals(rsd(-430_000), s.freeAfterUpcoming)
    }

    @Test
    fun `a finished month has no upcoming payments`() {
        val s = summary(listOf(template(rsd(4_000_000), Frequency.MONTHLY, start = "2026-01-25", next = "2026-11-25")), today = LocalDate.of(2026, 12, 3))
        assertEquals(rsd(0), s.upcoming.total)
    }
}
