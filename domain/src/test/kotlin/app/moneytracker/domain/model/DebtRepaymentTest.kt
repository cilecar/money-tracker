package app.moneytracker.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class DebtRepaymentTest {

    // 1 EUR = 100 RSD = 100 RUB
    private val rates = RateSnapshot(BigDecimal("100"), BigDecimal("100"), LocalDate.of(2026, 10, 1))
    private val at = Instant.parse("2026-10-14T10:00:00Z")

    private fun rsd(minor: Long) = Money(minor, CurrencyCode.RSD)
    private fun eur(minor: Long) = Money(minor, CurrencyCode.EUR)

    private fun debt(
        id: Long,
        amount: Money,
        date: LocalDate,
        direction: DebtDirection = DebtDirection.OWED_TO_ME,
        alreadySettled: List<Settlement> = emptyList(),
    ) = Debt(
        ref = DebtRef(direction, id),
        personId = 1,
        amount = amount,
        categoryId = 5,
        localDate = date,
        comment = "d$id",
        expenseAccountId = 1,
        settlements = alreadySettled,
    )

    @Test
    fun `allocates oldest first and partially settles the last debt`() {
        val d1 = debt(1, rsd(1200_00), LocalDate.of(2026, 10, 10))
        val d2 = debt(2, rsd(900_00), LocalDate.of(2026, 10, 12))
        val d3 = debt(3, rsd(700_00), LocalDate.of(2026, 10, 15))

        // Передаём вперемешку — алгоритм обязан отсортировать от старых к новым.
        val plan = planDebtRepayment(listOf(d3, d1, d2), DebtDirection.OWED_TO_ME, rsd(2000_00), rates)

        assertEquals(2, plan.allocations.size)
        assertEquals(d1.ref, plan.allocations[0].debt.ref)
        assertEquals(rsd(1200_00), plan.allocations[0].accountAmount)
        assertEquals(rsd(1200_00), plan.allocations[0].debtAmount)
        assertTrue(plan.allocations[0].closesDebt)

        assertEquals(d2.ref, plan.allocations[1].debt.ref)
        assertEquals(rsd(800_00), plan.allocations[1].accountAmount)
        assertEquals(rsd(800_00), plan.allocations[1].debtAmount)
        assertFalse(plan.allocations[1].closesDebt)
        assertEquals(rsd(100_00), plan.allocations[1].remainingAfter)

        assertEquals(rsd(2000_00), plan.applied)
        assertEquals(rsd(0), plan.unallocated)
    }

    @Test
    fun `continues from remaining amount of already partially settled debt`() {
        val partial = Settlement.create(1, rsd(800_00), at, ZoneOffset.UTC)
        val d2 = debt(2, rsd(900_00), LocalDate.of(2026, 10, 12), alreadySettled = listOf(partial))
        val d3 = debt(3, rsd(700_00), LocalDate.of(2026, 10, 15))

        val plan = planDebtRepayment(listOf(d2, d3), DebtDirection.OWED_TO_ME, rsd(800_00), rates)

        assertEquals(2, plan.allocations.size)
        assertEquals(rsd(100_00), plan.allocations[0].debtAmount)
        assertTrue(plan.allocations[0].closesDebt)
        assertEquals(rsd(700_00), plan.allocations[1].debtAmount)
        assertTrue(plan.allocations[1].closesDebt)
        assertEquals(rsd(800_00), plan.applied)
        assertEquals(rsd(0), plan.unallocated)
    }

    @Test
    fun `overpayment closes all debts and reports unallocated remainder`() {
        val d1 = debt(1, rsd(1000_00), LocalDate.of(2026, 10, 10))
        val d2 = debt(2, rsd(500_00), LocalDate.of(2026, 10, 11))

        val plan = planDebtRepayment(listOf(d1, d2), DebtDirection.OWED_TO_ME, rsd(2000_00), rates)

        assertEquals(2, plan.allocations.size)
        assertTrue(plan.allocations.all { it.closesDebt })
        assertEquals(rsd(1500_00), plan.applied)
        assertEquals(rsd(500_00), plan.unallocated)
    }

    @Test
    fun `respects direction and skips already settled debts`() {
        val settled = debt(1, rsd(1000_00), LocalDate.of(2026, 10, 1), alreadySettled = listOf(Settlement.create(1, rsd(1000_00), at, ZoneOffset.UTC)))
        val iOwe = debt(2, rsd(1000_00), LocalDate.of(2026, 10, 2), direction = DebtDirection.I_OWE)
        val owedToMe = debt(3, rsd(600_00), LocalDate.of(2026, 10, 3), direction = DebtDirection.OWED_TO_ME)

        val plan = planDebtRepayment(listOf(settled, iOwe, owedToMe), DebtDirection.OWED_TO_ME, rsd(600_00), rates)

        assertEquals(listOf(owedToMe.ref), plan.allocations.map { it.debt.ref })
    }

    @Test
    fun `handles cross-currency full and partial allocations using rates`() {
        val eurDebt1 = debt(1, eur(10_00), LocalDate.of(2026, 10, 10)) // 1000 RSD
        val eurDebt2 = debt(2, eur(10_00), LocalDate.of(2026, 10, 12)) // 1000 RSD

        val plan = planDebtRepayment(listOf(eurDebt1, eurDebt2), DebtDirection.OWED_TO_ME, rsd(1500_00), rates)

        assertEquals(2, plan.allocations.size)
        assertEquals(rsd(1000_00), plan.allocations[0].accountAmount)
        assertEquals(eur(10_00), plan.allocations[0].debtAmount)
        assertTrue(plan.allocations[0].closesDebt)

        assertEquals(rsd(500_00), plan.allocations[1].accountAmount)
        assertEquals(eur(5_00), plan.allocations[1].debtAmount)
        assertEquals(eur(5_00), plan.allocations[1].remainingAfter)
        assertEquals(rsd(1500_00), plan.applied)
        assertEquals(rsd(0), plan.unallocated)
    }

    @Test
    fun `skips foreign currency debts when rates are missing`() {
        val eurDebt = debt(1, eur(10_00), LocalDate.of(2026, 10, 10))
        val rsdDebt = debt(2, rsd(500_00), LocalDate.of(2026, 10, 12))

        val plan = planDebtRepayment(listOf(eurDebt, rsdDebt), DebtDirection.OWED_TO_ME, rsd(500_00), rates = null)

        assertEquals(listOf(rsdDebt.ref), plan.allocations.map { it.debt.ref })
        assertEquals(listOf(eurDebt), plan.skippedWithoutRates)
        assertEquals(rsd(500_00), plan.applied)
    }

    @Test
    fun `breaks same-date ties by debt id`() {
        val day = LocalDate.of(2026, 10, 10)
        val d2 = debt(2, rsd(500_00), day)
        val d1 = debt(1, rsd(500_00), day)

        val plan = planDebtRepayment(listOf(d2, d1), DebtDirection.OWED_TO_ME, rsd(500_00), rates)

        assertEquals(listOf(d1.ref), plan.allocations.map { it.debt.ref })
    }

    @Test
    fun `rejects non-positive payment`() {
        assertThrows(IllegalArgumentException::class.java) {
            planDebtRepayment(emptyList(), DebtDirection.OWED_TO_ME, rsd(0), rates)
        }
    }
}
