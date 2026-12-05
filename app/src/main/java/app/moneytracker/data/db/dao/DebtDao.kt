package app.moneytracker.data.db.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import app.moneytracker.data.db.entity.DebtSettlementEntity
import app.moneytracker.data.db.entity.ExpenseShareEntity
import app.moneytracker.data.db.entity.PaidForMeEntity
import app.moneytracker.data.db.entity.PersonEntity
import app.moneytracker.domain.model.CurrencyCode
import kotlinx.coroutines.flow.Flow
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

@Dao
abstract class PersonDao {
    @Query("SELECT * FROM person WHERE archived = 0 OR :includeArchived ORDER BY sort_order, id")
    abstract fun observeAll(includeArchived: Boolean): Flow<List<PersonEntity>>

    @Query("SELECT * FROM person ORDER BY id")
    abstract suspend fun getAll(): List<PersonEntity>

    @Query("SELECT * FROM person WHERE id = :id")
    abstract suspend fun get(id: Long): PersonEntity?

    @Upsert
    abstract suspend fun upsert(person: PersonEntity): Long

    @Query("UPDATE person SET archived = :archived WHERE id = :id")
    abstract suspend fun setArchived(id: Long, archived: Boolean)

    @Query("SELECT COALESCE(MAX(sort_order), -1) + 1 FROM person")
    abstract suspend fun nextSortOrder(): Int
}

/**
 * Доля вместе с тем, что она берёт у расхода: валюта суммы, категория, дата, комментарий, счёт.
 * Своих колонок для этого у доли нет — поэтому доли читаются только через JOIN с расходом.
 */
data class ShareRow(
    @Embedded val share: ExpenseShareEntity,
    @ColumnInfo(name = "e_currency") val expenseCurrency: CurrencyCode,
    @ColumnInfo(name = "e_category_id") val expenseCategoryId: Long,
    @ColumnInfo(name = "e_local_date") val expenseLocalDate: LocalDate,
    @ColumnInfo(name = "e_comment") val expenseComment: String?,
    @ColumnInfo(name = "e_account_id") val expenseAccountId: Long,
)

/** Одно погашение доли вместе с данными доли и расхода — для ленты операций. */
data class ShareSettlementRow(
    @Embedded val shareRow: ShareRow,
    @Embedded(prefix = "ds_") val settlement: DebtSettlementEntity,
)

/** Одно погашение записи «за меня заплатили» — для ленты операций. */
data class PaidForMeSettlementRow(
    @Embedded val paidForMe: PaidForMeEntity,
    @Embedded(prefix = "ds_") val settlement: DebtSettlementEntity,
)

@Dao
abstract class DebtDao {
    // --- Доли ---

    @Query("$SHARE_ROW WHERE s.expense_id = :expenseId ORDER BY s.id")
    abstract suspend fun sharesForExpense(expenseId: Long): List<ShareRow>

    /** Границы — epochDay даты **расхода**; без границы — Long.MIN_VALUE / Long.MAX_VALUE. */
    @Query("$SHARE_ROW WHERE e.local_date BETWEEN :from AND :to ORDER BY s.id")
    abstract fun observeSharesBetween(from: Long, to: Long): Flow<List<ShareRow>>

    /** personId 0 — все люди. */
    @Query("$SHARE_ROW WHERE :personId = 0 OR s.person_id = :personId ORDER BY e.local_date DESC, s.id DESC")
    abstract fun observeShareDebts(personId: Long): Flow<List<ShareRow>>

    @Query("$SHARE_ROW WHERE s.person_id = :personId ORDER BY e.local_date ASC, s.id ASC")
    abstract suspend fun shareDebtsForPerson(personId: Long): List<ShareRow>

    @Query("$SHARE_ROW WHERE s.id = :id")
    abstract suspend fun shareRow(id: Long): ShareRow?

    @Query("SELECT * FROM expense_share ORDER BY id")
    abstract suspend fun getAllShares(): List<ExpenseShareEntity>

    @Insert
    abstract suspend fun insertShares(shares: List<ExpenseShareEntity>)

    /** Удаляет только доли без каких-либо погашений (даже частичных). */
    @Query(
        """
        DELETE FROM expense_share WHERE expense_id = :expenseId
            AND NOT EXISTS (SELECT 1 FROM debt_settlement WHERE share_id = expense_share.id)
        """,
    )
    abstract suspend fun deleteUnsettledShares(expenseId: Long)

    // --- «За меня заплатили» ---

    @Query("SELECT * FROM paid_for_me WHERE local_date BETWEEN :from AND :to ORDER BY occurred_at DESC, id DESC")
    abstract fun observePaidForMeBetween(from: Long, to: Long): Flow<List<PaidForMeEntity>>

    /** personId 0 — все люди. */
    @Query("SELECT * FROM paid_for_me WHERE :personId = 0 OR person_id = :personId ORDER BY local_date DESC, id DESC")
    abstract fun observePaidForMeDebts(personId: Long): Flow<List<PaidForMeEntity>>

    @Query("SELECT * FROM paid_for_me WHERE person_id = :personId ORDER BY local_date ASC, id ASC")
    abstract suspend fun paidForMeDebtsForPerson(personId: Long): List<PaidForMeEntity>

    @Query("SELECT * FROM paid_for_me WHERE id = :id")
    abstract suspend fun getPaidForMe(id: Long): PaidForMeEntity?

    @Query("SELECT * FROM paid_for_me ORDER BY id")
    abstract suspend fun getAllPaidForMe(): List<PaidForMeEntity>

    @Insert
    abstract suspend fun insertPaidForMe(entity: PaidForMeEntity): Long

    @Update
    abstract suspend fun updatePaidForMe(entity: PaidForMeEntity)

    @Query("DELETE FROM paid_for_me WHERE id = :id")
    abstract suspend fun deletePaidForMe(id: Long)

    @Query("SELECT * FROM paid_for_me WHERE rate_date IS NULL")
    abstract suspend fun getPaidForMeWithoutRates(): List<PaidForMeEntity>

    /** Compare-and-set, как [ExpenseDao.fillRates]. */
    @Query(
        """
        UPDATE paid_for_me SET
            rate_rsd_per_eur = :rsdPerEur, rate_rub_per_eur = :rubPerEur, rate_usdt_per_eur = :usdtPerEur, rate_date = :rateDate,
            rsd_minor = :rsdMinor, eur_minor = :eurMinor, rub_minor = :rubMinor, updated_at = :updatedAt
        WHERE id = :id AND rate_date IS NULL AND amount_minor = :amountMinor AND currency = :currency
        """,
    )
    abstract suspend fun fillPaidForMeRates(
        id: Long,
        amountMinor: Long,
        currency: String,
        rsdPerEur: BigDecimal,
        rubPerEur: BigDecimal,
        usdtPerEur: BigDecimal?,
        rateDate: LocalDate,
        rsdMinor: Long,
        eurMinor: Long,
        rubMinor: Long,
        updatedAt: Instant,
    ): Int

    // --- Погашения ---

    @Query("SELECT * FROM debt_settlement ORDER BY occurred_at ASC, id ASC")
    abstract suspend fun getAllSettlements(): List<DebtSettlementEntity>

    @Query(
        """
        SELECT ds.* FROM debt_settlement ds
        JOIN expense_share s ON s.id = ds.share_id
        WHERE :personId = 0 OR s.person_id = :personId
        ORDER BY ds.occurred_at ASC, ds.id ASC
        """,
    )
    abstract fun observeSettlementsForShares(personId: Long): Flow<List<DebtSettlementEntity>>

    @Query(
        """
        SELECT ds.* FROM debt_settlement ds
        JOIN paid_for_me p ON p.id = ds.paid_for_me_id
        WHERE :personId = 0 OR p.person_id = :personId
        ORDER BY ds.occurred_at ASC, ds.id ASC
        """,
    )
    abstract fun observeSettlementsForPaidForMe(personId: Long): Flow<List<DebtSettlementEntity>>

    @Query("SELECT ds.* FROM debt_settlement ds JOIN expense_share s ON s.id = ds.share_id WHERE s.person_id = :personId ORDER BY ds.occurred_at ASC, ds.id ASC")
    abstract suspend fun settlementsForSharePerson(personId: Long): List<DebtSettlementEntity>

    @Query("SELECT ds.* FROM debt_settlement ds JOIN paid_for_me p ON p.id = ds.paid_for_me_id WHERE p.person_id = :personId ORDER BY ds.occurred_at ASC, ds.id ASC")
    abstract suspend fun settlementsForPaidForMePerson(personId: Long): List<DebtSettlementEntity>

    @Query("SELECT * FROM debt_settlement WHERE share_id = :shareId ORDER BY occurred_at ASC, id ASC")
    abstract suspend fun settlementsForShare(shareId: Long): List<DebtSettlementEntity>

    @Query("SELECT * FROM debt_settlement WHERE share_id IN (:shareIds) ORDER BY occurred_at ASC, id ASC")
    abstract suspend fun settlementsForShares(shareIds: List<Long>): List<DebtSettlementEntity>

    @Query("SELECT * FROM debt_settlement WHERE paid_for_me_id = :paidForMeId ORDER BY occurred_at ASC, id ASC")
    abstract suspend fun settlementsForPaidForMe(paidForMeId: Long): List<DebtSettlementEntity>

    @Query("SELECT COALESCE(SUM(debt_amount_minor), 0) FROM debt_settlement WHERE share_id = :shareId")
    abstract suspend fun settledDebtAmountForShare(shareId: Long): Long

    @Query("SELECT COALESCE(SUM(debt_amount_minor), 0) FROM debt_settlement WHERE paid_for_me_id = :paidForMeId")
    abstract suspend fun settledDebtAmountForPaidForMe(paidForMeId: Long): Long

    @Query(
        """
        SELECT s.*, e.currency AS e_currency, e.category_id AS e_category_id, e.local_date AS e_local_date,
            e.comment AS e_comment, e.account_id AS e_account_id,
            $DS_COLS
        FROM debt_settlement ds
        JOIN expense_share s ON s.id = ds.share_id
        JOIN expense e ON e.id = s.expense_id
        WHERE ds.local_date BETWEEN :from AND :to
        ORDER BY ds.occurred_at DESC, ds.id DESC
        """,
    )
    abstract fun observeShareSettlementsBetween(from: Long, to: Long): Flow<List<ShareSettlementRow>>

    @Query(
        """
        SELECT p.*, $DS_COLS
        FROM debt_settlement ds
        JOIN paid_for_me p ON p.id = ds.paid_for_me_id
        WHERE ds.local_date BETWEEN :from AND :to
        ORDER BY ds.occurred_at DESC, ds.id DESC
        """,
    )
    abstract fun observePaidForMeSettlementsBetween(from: Long, to: Long): Flow<List<PaidForMeSettlementRow>>

    @Insert
    abstract suspend fun insertSettlement(entity: DebtSettlementEntity): Long

    @Insert
    abstract suspend fun insertSettlements(entities: List<DebtSettlementEntity>)

    @Query("DELETE FROM debt_settlement WHERE id = :id")
    abstract suspend fun deleteSettlement(id: Long)

    @Query("DELETE FROM debt_settlement WHERE share_id = :shareId")
    abstract suspend fun deleteSettlementsForShare(shareId: Long)

    @Query("DELETE FROM debt_settlement WHERE paid_for_me_id = :paidForMeId")
    abstract suspend fun deleteSettlementsForPaidForMe(paidForMeId: Long)

    private companion object {
        const val SHARE_ROW = """
            SELECT s.*, e.currency AS e_currency, e.category_id AS e_category_id, e.local_date AS e_local_date,
                e.comment AS e_comment, e.account_id AS e_account_id
            FROM expense_share s JOIN expense e ON e.id = s.expense_id
        """

        const val DS_COLS = """
            ds.id AS ds_id, ds.share_id AS ds_share_id, ds.paid_for_me_id AS ds_paid_for_me_id,
            ds.account_id AS ds_account_id, ds.amount_minor AS ds_amount_minor, ds.currency AS ds_currency,
            ds.debt_amount_minor AS ds_debt_amount_minor, ds.occurred_at AS ds_occurred_at,
            ds.local_date AS ds_local_date, ds.created_at AS ds_created_at
        """
    }
}
