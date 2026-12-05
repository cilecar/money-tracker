package app.moneytracker.ui.debts

import app.moneytracker.domain.model.Account
import app.moneytracker.domain.model.AccountType
import app.moneytracker.domain.model.CurrencyCode
import app.moneytracker.domain.model.Debt
import app.moneytracker.domain.model.DebtDirection
import app.moneytracker.domain.model.DebtRef
import app.moneytracker.domain.model.DebtSummary
import app.moneytracker.domain.model.Money
import app.moneytracker.domain.model.Person
import app.moneytracker.domain.model.PersonBalance
import app.moneytracker.domain.model.Settlement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class DebtsUiStateTest {
    private val petya = Person(id = 1, name = "Петя")
    private val vasya = Person(id = 2, name = "Вася")
    private val masha = Person(id = 3, name = "Маша", archived = true)
    private val olya = Person(id = 4, name = "Оля", archived = true)

    @Test
    fun `people split into open debts, others and archive`() {
        val rsd = Money(100, CurrencyCode.RSD)
        // У Оли (в архиве) открытый долг — она в основном списке, а не в архиве.
        val summary = DebtSummary(rsd, rsd, listOf(PersonBalance(petya, rsd, 1, false), PersonBalance(olya, rsd, 1, false)), false)
        val state = debtsUiState(summary, listOf(petya, vasya, masha, olya))
        assertEquals(listOf(vasya), state.others)
        // Архивного без долгов иначе не открыть и не вернуть из архива.
        assertEquals(listOf(masha), state.archived)
    }

    @Test
    fun `person debts ui state previews FIFO repayment and uses remaining amount as default`() {
        val cash = Account(id = 1, name = "Наличные", type = AccountType.CASH, currency = CurrencyCode.RSD, openingDate = LocalDate.of(2026, 1, 1))
        val partial = Settlement.create(1, Money(300_00, CurrencyCode.RSD), Instant.parse("2026-10-14T10:00:00Z"), ZoneOffset.UTC)
        val older = Debt(
            ref = DebtRef(DebtDirection.OWED_TO_ME, 1), personId = 1, amount = Money(1000_00, CurrencyCode.RSD),
            categoryId = 1, localDate = LocalDate.of(2026, 10, 10), comment = "Ужин", expenseAccountId = 1,
            settlements = listOf(partial),
        )
        val newer = Debt(
            ref = DebtRef(DebtDirection.OWED_TO_ME, 2), personId = 1, amount = Money(500_00, CurrencyCode.RSD),
            categoryId = 1, localDate = LocalDate.of(2026, 10, 12), comment = "Кино", expenseAccountId = 1,
        )
        val state = PersonDebtsUiState(
            person = petya,
            open = listOf(DebtRow(newer, null, null), DebtRow(older, null, null)),
            accounts = listOf(cash),
        )
        // По умолчанию подставляется остаток 700, а не исходные 1000.
        assertEquals("700", state.defaultAmountText(older, cash))

        val plan = state.previewRepayment(DebtDirection.OWED_TO_ME, cash, "900")
        assertNotNull(plan)
        assertEquals(2, plan!!.allocations.size)
        assertEquals(older.ref, plan.allocations[0].debt.ref)
        assertEquals(Money(700_00, CurrencyCode.RSD), plan.allocations[0].debtAmount)
        assertEquals(newer.ref, plan.allocations[1].debt.ref)
        assertEquals(Money(200_00, CurrencyCode.RSD), plan.allocations[1].debtAmount)
        assertEquals(Money(300_00, CurrencyCode.RSD), plan.allocations[1].remainingAfter)
    }
}
