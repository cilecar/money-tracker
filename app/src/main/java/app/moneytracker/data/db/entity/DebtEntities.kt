package app.moneytracker.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import app.moneytracker.domain.model.CurrencyCode
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

@Entity(tableName = "person")
data class PersonEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val archived: Boolean,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
)

/**
 * «Мне должны»: доля в расходе. Валюту, категорию, дату и курс берёт у расхода — поэтому без своих колонок.
 * Удаляется вместе с расходом (если нет погашений: на них стоит RESTRICT).
 */
@Entity(
    tableName = "expense_share",
    foreignKeys = [
        ForeignKey(ExpenseEntity::class, ["id"], ["expense_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(PersonEntity::class, ["id"], ["person_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [
        Index("expense_id", "person_id", unique = true),
        Index("person_id"),
    ],
)
data class ExpenseShareEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "expense_id") val expenseId: Long,
    @ColumnInfo(name = "person_id") val personId: Long,
    /** В валюте расхода. */
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    @ColumnInfo(name = "created_at") val createdAt: Instant,
    @ColumnInfo(name = "updated_at") val updatedAt: Instant,
)

/** «За меня заплатили»: расход без счёта. Колонки снапшота курса — как у [RefundEntity]. */
@Entity(
    tableName = "paid_for_me",
    foreignKeys = [
        ForeignKey(PersonEntity::class, ["id"], ["person_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(CategoryEntity::class, ["id"], ["category_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [
        Index("person_id"),
        Index("local_date"),
        Index("category_id"),
        Index("rate_date"),
    ],
)
data class PaidForMeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "person_id") val personId: Long,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    val currency: CurrencyCode,
    @ColumnInfo(name = "category_id") val categoryId: Long,
    @ColumnInfo(name = "occurred_at") val occurredAt: Instant,
    @ColumnInfo(name = "local_date") val localDate: LocalDate,
    val comment: String?,
    @ColumnInfo(name = "rate_rsd_per_eur") val rateRsdPerEur: BigDecimal?,
    @ColumnInfo(name = "rate_rub_per_eur") val rateRubPerEur: BigDecimal?,
    @ColumnInfo(name = "rate_usdt_per_eur") val rateUsdtPerEur: BigDecimal?,
    @ColumnInfo(name = "rate_date") val rateDate: LocalDate?,
    @ColumnInfo(name = "rsd_minor") val rsdMinor: Long?,
    @ColumnInfo(name = "eur_minor") val eurMinor: Long?,
    @ColumnInfo(name = "rub_minor") val rubMinor: Long?,
    @ColumnInfo(name = "created_at") val createdAt: Instant,
    @ColumnInfo(name = "updated_at") val updatedAt: Instant,
)

/**
 * Погашение долга (полное или частичное). Ровно одна из ссылок [shareId] / [paidForMeId] заполнена.
 * [amountMinor] — сколько реально пришло на счёт или ушло с него (в валюте счёта [currency]),
 * [debtAmountMinor] — какую часть долга закрыло это погашение (в валюте самого долга).
 */
@Entity(
    tableName = "debt_settlement",
    foreignKeys = [
        ForeignKey(ExpenseShareEntity::class, ["id"], ["share_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(PaidForMeEntity::class, ["id"], ["paid_for_me_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(AccountEntity::class, ["id"], ["account_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [
        Index("share_id"),
        Index("paid_for_me_id"),
        Index("account_id"),
        Index("local_date"),
    ],
)
data class DebtSettlementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "share_id") val shareId: Long? = null,
    @ColumnInfo(name = "paid_for_me_id") val paidForMeId: Long? = null,
    @ColumnInfo(name = "account_id") val accountId: Long,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    val currency: CurrencyCode,
    @ColumnInfo(name = "debt_amount_minor") val debtAmountMinor: Long,
    @ColumnInfo(name = "occurred_at") val occurredAt: Instant,
    @ColumnInfo(name = "local_date") val localDate: LocalDate,
    @ColumnInfo(name = "created_at") val createdAt: Instant,
)
