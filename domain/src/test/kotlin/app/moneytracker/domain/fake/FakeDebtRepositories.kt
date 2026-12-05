package app.moneytracker.domain.fake

import app.moneytracker.domain.model.Debt
import app.moneytracker.domain.model.DebtDirection
import app.moneytracker.domain.model.DebtRef
import app.moneytracker.domain.model.ExpenseShare
import app.moneytracker.domain.model.PaidForMe
import app.moneytracker.domain.model.Person
import app.moneytracker.domain.model.SettledDebt
import app.moneytracker.domain.model.Settlement
import app.moneytracker.domain.repository.DebtRepository
import app.moneytracker.domain.repository.PersonRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.LocalDate

private fun LocalDate.within(from: LocalDate?, to: LocalDate?) = (from == null || this >= from) && (to == null || this <= to)

class FakePersonRepository(initial: List<Person> = emptyList()) : PersonRepository {
    val items = MutableStateFlow(initial.associateBy { it.id })
    private var nextId = (initial.maxOfOrNull { it.id } ?: 0) + 1

    override fun observeAll(includeArchived: Boolean): Flow<List<Person>> =
        items.map { m -> m.values.filter { includeArchived || !it.archived }.sortedWith(compareBy({ it.sortOrder }, { it.id })) }
    override suspend fun get(id: Long) = items.value[id]
    override suspend fun upsert(person: Person): Long {
        val id = if (person.id == 0L) nextId++ else person.id
        items.value += id to person.copy(id = id)
        return id
    }
    override suspend fun setArchived(id: Long, archived: Boolean) {
        items.value[id]?.let { items.value += id to it.copy(archived = archived) }
    }
    override suspend fun nextSortOrder() = (items.value.values.maxOfOrNull { it.sortOrder } ?: -1) + 1
}

/** Доли читает из [expenses] — там они сохраняются вместе с расходом. */
class FakeDebtRepository(private val expenses: FakeExpenseRepository) : DebtRepository {
    val paidForMe = MutableStateFlow<Map<Long, PaidForMe>>(emptyMap())
    private var nextId = 1L
    private var nextSettlementId = 1L

    override suspend fun getSharesForExpense(expenseId: Long) = expenses.shares.value.values.filter { it.expenseId == expenseId }
    override fun observeSharesBetween(from: LocalDate?, to: LocalDate?): Flow<List<ExpenseShare>> =
        combine(expenses.items, expenses.shares) { e, s -> s.values.filter { e[it.expenseId]?.localDate?.within(from, to) == true } }

    override fun observePaidForMeBetween(from: LocalDate?, to: LocalDate?) =
        paidForMe.map { m -> m.values.filter { it.localDate.within(from, to) }.sortedByDescending { it.occurredAt } }
    override suspend fun getPaidForMe(id: Long) = paidForMe.value[id]
    override suspend fun insertPaidForMe(paidForMe: PaidForMe): Long {
        val id = if (paidForMe.id == 0L) nextId++ else paidForMe.id
        this.paidForMe.value += id to paidForMe.copy(id = id)
        return id
    }
    override suspend fun updatePaidForMe(paidForMe: PaidForMe) {
        val stored = this.paidForMe.value[paidForMe.id] ?: return
        this.paidForMe.value += paidForMe.id to paidForMe.copy(settlements = stored.settlements)
    }
    override suspend fun deletePaidForMe(id: Long) { paidForMe.value -= id }
    override suspend fun getPaidForMeWithoutRates() = paidForMe.value.values.filter { it.rates == null }
    override suspend fun fillPaidForMeRates(paidForMe: PaidForMe): Boolean {
        val stored = this.paidForMe.value[paidForMe.id]?.takeIf { it.rates == null && it.amount == paidForMe.amount } ?: return false
        this.paidForMe.value += paidForMe.id to stored.copy(rates = paidForMe.rates, converted = paidForMe.converted, updatedAt = paidForMe.updatedAt)
        return true
    }

    private fun debts(e: Map<Long, app.moneytracker.domain.model.Expense>, s: Map<Long, ExpenseShare>, p: Map<Long, PaidForMe>): List<Debt> =
        s.values.mapNotNull { share -> e[share.expenseId]?.let { Debt.of(share, it) } } + p.values.map { Debt.of(it) }

    private val all = combine(expenses.items, expenses.shares, paidForMe, ::debts)

    override fun observeDebts(personId: Long?) = all.map { list -> list.filter { personId == null || it.personId == personId } }

    override suspend fun getOpenDebts(personId: Long, direction: DebtDirection): List<Debt> =
        debts(expenses.items.value, expenses.shares.value, paidForMe.value)
            .filter { it.personId == personId && it.ref.direction == direction && !it.isSettled }

    override fun observeSettledBetween(from: LocalDate?, to: LocalDate?): Flow<List<SettledDebt>> =
        all.map { list ->
            list.flatMap { d -> d.settlements.filter { it.localDate.within(from, to) }.map { SettledDebt(d, it) } }
        }

    override suspend fun getDebt(ref: DebtRef) = debts(expenses.items.value, expenses.shares.value, paidForMe.value).firstOrNull { it.ref == ref }

    override suspend fun settle(ref: DebtRef, settlement: Settlement): Boolean = settleAll(listOf(ref to settlement))

    override suspend fun settleAll(items: List<Pair<DebtRef, Settlement>>): Boolean {
        if (items.isEmpty()) return true
        val neededByRef = items.groupBy({ it.first }, { it.second.debtAmount.minor }).mapValues { (_, list) -> list.sum() }
        for ((ref, needed) in neededByRef) {
            val remaining = remainingMinor(ref) ?: return false
            if (remaining < needed) return false
        }
        for ((ref, raw) in items) {
            val s = raw.copy(id = if (raw.id == 0L) nextSettlementId++ else raw.id)
            when (ref.direction) {
                DebtDirection.OWED_TO_ME -> {
                    val share = expenses.shares.value.getValue(ref.id)
                    expenses.shares.value += ref.id to share.copy(settlements = share.settlements + s)
                }
                DebtDirection.I_OWE -> {
                    val p = paidForMe.value.getValue(ref.id)
                    paidForMe.value += ref.id to p.copy(settlements = p.settlements + s)
                }
            }
        }
        return true
    }

    private fun remainingMinor(ref: DebtRef): Long? = when (ref.direction) {
        DebtDirection.OWED_TO_ME -> expenses.shares.value[ref.id]?.remainingAmount?.minor
        DebtDirection.I_OWE -> paidForMe.value[ref.id]?.remainingAmount?.minor
    }

    override suspend fun unsettle(ref: DebtRef) {
        when (ref.direction) {
            DebtDirection.OWED_TO_ME -> expenses.shares.value[ref.id]?.let { expenses.shares.value += ref.id to it.copy(settlements = emptyList()) }
            DebtDirection.I_OWE -> paidForMe.value[ref.id]?.let { paidForMe.value += ref.id to it.copy(settlements = emptyList()) }
        }
    }

    override suspend fun deleteSettlement(settlementId: Long) {
        expenses.shares.value = expenses.shares.value.mapValues { (_, s) ->
            if (s.settlements.any { it.id == settlementId }) s.copy(settlements = s.settlements.filterNot { it.id == settlementId }) else s
        }
        paidForMe.value = paidForMe.value.mapValues { (_, p) ->
            if (p.settlements.any { it.id == settlementId }) p.copy(settlements = p.settlements.filterNot { it.id == settlementId }) else p
        }
    }
}
