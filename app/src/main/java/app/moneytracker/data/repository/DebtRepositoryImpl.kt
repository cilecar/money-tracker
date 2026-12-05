package app.moneytracker.data.repository

import androidx.room.withTransaction
import app.moneytracker.data.db.AppDatabase
import app.moneytracker.data.db.dao.DebtDao
import app.moneytracker.data.db.dao.PersonDao
import app.moneytracker.data.db.toDebt
import app.moneytracker.data.db.toDomain
import app.moneytracker.data.db.toEntity
import app.moneytracker.data.db.toSettledDebt
import app.moneytracker.domain.model.Debt
import app.moneytracker.domain.model.DebtDirection
import app.moneytracker.domain.model.DebtRef
import app.moneytracker.domain.model.ExpenseShare
import app.moneytracker.domain.model.PaidForMe
import app.moneytracker.domain.model.Person
import app.moneytracker.domain.model.SettledDebt
import app.moneytracker.domain.model.Settlement
import app.moneytracker.domain.model.usableFor
import app.moneytracker.domain.repository.DebtRepository
import app.moneytracker.domain.repository.PersonRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import javax.inject.Inject

private fun LocalDate?.dayOr(default: Long) = this?.toEpochDay() ?: default

class PersonRepositoryImpl @Inject constructor(private val dao: PersonDao) : PersonRepository {
    override fun observeAll(includeArchived: Boolean): Flow<List<Person>> =
        dao.observeAll(includeArchived).map { list -> list.map { it.toDomain() } }

    override suspend fun get(id: Long) = dao.get(id)?.toDomain()

    override suspend fun upsert(person: Person): Long {
        val id = dao.upsert(person.toEntity())
        // @Upsert при обновлении возвращает -1.
        return if (person.id != 0L) person.id else id
    }

    override suspend fun setArchived(id: Long, archived: Boolean) = dao.setArchived(id, archived)

    override suspend fun nextSortOrder() = dao.nextSortOrder()
}

class DebtRepositoryImpl @Inject constructor(
    private val db: AppDatabase,
    private val dao: DebtDao,
) : DebtRepository {
    override suspend fun getSharesForExpense(expenseId: Long): List<ExpenseShare> {
        val rows = dao.sharesForExpense(expenseId)
        if (rows.isEmpty()) return emptyList()
        val byShare = dao.settlementsForShares(rows.map { it.share.id }).groupBy { it.shareId }
        return rows.map { r -> r.toDomain(byShare[r.share.id].orEmpty().map { it.toDomain(r.expenseCurrency) }) }
    }

    override fun observeSharesBetween(from: LocalDate?, to: LocalDate?): Flow<List<ExpenseShare>> = combine(
        dao.observeSharesBetween(from.dayOr(Long.MIN_VALUE), to.dayOr(Long.MAX_VALUE)),
        dao.observeSettlementsForShares(0),
    ) { rows, settlements ->
        val byShare = settlements.groupBy { it.shareId }
        rows.map { r -> r.toDomain(byShare[r.share.id].orEmpty().map { it.toDomain(r.expenseCurrency) }) }
    }

    override fun observePaidForMeBetween(from: LocalDate?, to: LocalDate?): Flow<List<PaidForMe>> = combine(
        dao.observePaidForMeBetween(from.dayOr(Long.MIN_VALUE), to.dayOr(Long.MAX_VALUE)),
        dao.observeSettlementsForPaidForMe(0),
    ) { rows, settlements ->
        val byPaid = settlements.groupBy { it.paidForMeId }
        rows.map { p -> p.toDomain(byPaid[p.id].orEmpty().map { it.toDomain(p.currency) }) }
    }

    override suspend fun getPaidForMe(id: Long): PaidForMe? {
        val entity = dao.getPaidForMe(id) ?: return null
        val settlements = dao.settlementsForPaidForMe(id).map { it.toDomain(entity.currency) }
        return entity.toDomain(settlements)
    }

    override suspend fun insertPaidForMe(paidForMe: PaidForMe): Long = dao.insertPaidForMe(paidForMe.toEntity())

    /**
     * Погашения хранятся в отдельной таблице и правятся только через [settle] / [unsettle].
     * Копия без курса не затирает курс, записанный после чтения, — как [IncomeRepositoryImpl.update].
     */
    override suspend fun updatePaidForMe(paidForMe: PaidForMe) {
        db.withTransaction {
            val stored = dao.getPaidForMe(paidForMe.id)?.toDomain() ?: return@withTransaction
            var toWrite = paidForMe
            if (toWrite.rates == null) {
                stored.rates.usableFor(toWrite.amount.currency)?.let { toWrite = toWrite.copy(rates = it, converted = it.convertAll(toWrite.amount)) }
            }
            dao.updatePaidForMe(toWrite.toEntity())
        }
    }

    override suspend fun deletePaidForMe(id: Long) = dao.deletePaidForMe(id)

    override suspend fun getPaidForMeWithoutRates() = dao.getPaidForMeWithoutRates().map { it.toDomain() }

    override suspend fun fillPaidForMeRates(paidForMe: PaidForMe): Boolean {
        val rates = requireNotNull(paidForMe.rates) { "Nothing to fill" }
        val converted = requireNotNull(paidForMe.converted)
        return dao.fillPaidForMeRates(
            paidForMe.id, paidForMe.amount.minor, paidForMe.amount.currency.name, rates.rsdPerEur, rates.rubPerEur, rates.usdtPerEur, rates.date,
            converted.rsdMinor, converted.eurMinor, converted.rubMinor, paidForMe.updatedAt,
        ) == 1
    }

    override fun observeDebts(personId: Long?): Flow<List<Debt>> {
        val pid = personId ?: 0L
        return combine(
            dao.observeShareDebts(pid),
            dao.observeSettlementsForShares(pid),
            dao.observePaidForMeDebts(pid),
            dao.observeSettlementsForPaidForMe(pid),
        ) { shares, shareSettlements, paid, paidSettlements ->
            val byShare = shareSettlements.groupBy { it.shareId }
            val byPaid = paidSettlements.groupBy { it.paidForMeId }
            shares.map { r -> r.toDebt(byShare[r.share.id].orEmpty().map { it.toDomain(r.expenseCurrency) }) } +
                paid.map { p -> Debt.of(p.toDomain(byPaid[p.id].orEmpty().map { it.toDomain(p.currency) })) }
        }
    }

    override suspend fun getOpenDebts(personId: Long, direction: DebtDirection): List<Debt> = when (direction) {
        DebtDirection.OWED_TO_ME -> {
            val rows = dao.shareDebtsForPerson(personId)
            val byShare = dao.settlementsForSharePerson(personId).groupBy { it.shareId }
            rows.map { r -> r.toDebt(byShare[r.share.id].orEmpty().map { it.toDomain(r.expenseCurrency) }) }
                .filter { !it.isSettled }
        }
        DebtDirection.I_OWE -> {
            val rows = dao.paidForMeDebtsForPerson(personId)
            val byPaid = dao.settlementsForPaidForMePerson(personId).groupBy { it.paidForMeId }
            rows.map { p -> Debt.of(p.toDomain(byPaid[p.id].orEmpty().map { it.toDomain(p.currency) })) }
                .filter { !it.isSettled }
        }
    }

    override fun observeSettledBetween(from: LocalDate?, to: LocalDate?): Flow<List<SettledDebt>> {
        val f = from.dayOr(Long.MIN_VALUE)
        val t = to.dayOr(Long.MAX_VALUE)
        return combine(dao.observeShareSettlementsBetween(f, t), dao.observePaidForMeSettlementsBetween(f, t)) { shares, paid ->
            shares.map { it.toSettledDebt() } + paid.map { it.toSettledDebt() }
        }
    }

    override suspend fun getDebt(ref: DebtRef): Debt? = when (ref.direction) {
        DebtDirection.OWED_TO_ME -> dao.shareRow(ref.id)?.let { row ->
            row.toDebt(dao.settlementsForShare(ref.id).map { it.toDomain(row.expenseCurrency) })
        }
        DebtDirection.I_OWE -> dao.getPaidForMe(ref.id)?.let { p ->
            Debt.of(p.toDomain(dao.settlementsForPaidForMe(ref.id).map { it.toDomain(p.currency) }))
        }
    }

    override suspend fun settle(ref: DebtRef, settlement: Settlement): Boolean = settleAll(listOf(ref to settlement))

    override suspend fun settleAll(items: List<Pair<DebtRef, Settlement>>): Boolean {
        if (items.isEmpty()) return true
        return db.withTransaction {
            val neededByRef = items.groupBy({ it.first }, { it.second.debtAmount.minor })
                .mapValues { (_, amounts) -> amounts.sum() }
            for ((ref, needed) in neededByRef) {
                val remaining = remainingMinor(ref) ?: return@withTransaction false
                if (remaining < needed) return@withTransaction false
            }
            val entities = items.map { (ref, s) ->
                when (ref.direction) {
                    DebtDirection.OWED_TO_ME -> s.copy(id = 0).toEntity(shareId = ref.id)
                    DebtDirection.I_OWE -> s.copy(id = 0).toEntity(paidForMeId = ref.id)
                }
            }
            dao.insertSettlements(entities)
            true
        }
    }

    private suspend fun remainingMinor(ref: DebtRef): Long? = when (ref.direction) {
        DebtDirection.OWED_TO_ME -> dao.shareRow(ref.id)?.let { row ->
            row.share.amountMinor - dao.settledDebtAmountForShare(ref.id)
        }
        DebtDirection.I_OWE -> dao.getPaidForMe(ref.id)?.let { p ->
            p.amountMinor - dao.settledDebtAmountForPaidForMe(ref.id)
        }
    }

    override suspend fun unsettle(ref: DebtRef) = when (ref.direction) {
        DebtDirection.OWED_TO_ME -> dao.deleteSettlementsForShare(ref.id)
        DebtDirection.I_OWE -> dao.deleteSettlementsForPaidForMe(ref.id)
    }

    override suspend fun deleteSettlement(settlementId: Long) = dao.deleteSettlement(settlementId)
}
