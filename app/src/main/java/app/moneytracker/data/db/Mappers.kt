package app.moneytracker.data.db

import app.moneytracker.data.db.dao.ExpenseWithTags
import app.moneytracker.data.db.dao.PaidForMeSettlementRow
import app.moneytracker.data.db.dao.ShareRow
import app.moneytracker.data.db.dao.ShareSettlementRow
import app.moneytracker.data.db.entity.DebtSettlementEntity
import app.moneytracker.data.db.entity.ExpenseShareEntity
import app.moneytracker.data.db.entity.PaidForMeEntity
import app.moneytracker.data.db.entity.PersonEntity
import app.moneytracker.data.db.entity.BalanceAdjustmentEntity
import app.moneytracker.data.db.entity.CapturedPurchaseEntity
import app.moneytracker.data.db.entity.CategoryEntity
import app.moneytracker.data.db.entity.ExchangeRateEntity
import app.moneytracker.data.db.entity.ExpenseEntity
import app.moneytracker.data.db.entity.AccountEntity
import app.moneytracker.data.db.entity.IncomeCategoryEntity
import app.moneytracker.data.db.entity.IncomeEntity
import app.moneytracker.data.db.entity.RecurringExpenseEntity
import app.moneytracker.data.db.entity.RefundEntity
import app.moneytracker.data.db.entity.TransferEntity
import app.moneytracker.domain.capture.CaptureStatus
import app.moneytracker.domain.capture.CapturedPurchase
import app.moneytracker.domain.capture.ForeignAmount
import app.moneytracker.domain.model.BalanceAdjustment
import app.moneytracker.domain.model.Category
import app.moneytracker.domain.model.ConvertedAmounts
import app.moneytracker.domain.model.Debt
import app.moneytracker.domain.model.DebtDirection
import app.moneytracker.domain.model.DebtRef
import app.moneytracker.domain.model.ExpenseShare
import app.moneytracker.domain.model.PaidForMe
import app.moneytracker.domain.model.Person
import app.moneytracker.domain.model.SettledDebt
import app.moneytracker.domain.model.Settlement
import app.moneytracker.domain.model.CurrencyCode
import app.moneytracker.domain.model.ExchangeRate
import app.moneytracker.domain.model.Expense
import app.moneytracker.domain.model.Income
import app.moneytracker.domain.model.IncomeCategory
import app.moneytracker.domain.model.Money
import app.moneytracker.domain.model.Refund
import app.moneytracker.domain.model.Transfer
import app.moneytracker.domain.model.Account
import app.moneytracker.domain.model.RateSnapshot
import app.moneytracker.domain.model.RecurringExpense
import java.math.BigDecimal
import java.time.LocalDate

fun ExpenseWithTags.toDomain(): Expense = with(expense) {
    Expense(
        id = id,
        amount = Money(amountMinor, currency),
        categoryId = categoryId,
        accountId = accountId,
        occurredAt = occurredAt,
        localDate = localDate,
        comment = comment,
        tags = tags.map { it.name }.sortedBy { it.lowercase() },
        rates = snapshot(rateRsdPerEur, rateRubPerEur, rateDate, rateUsdtPerEur),
        converted = if (rsdMinor != null && eurMinor != null && rubMinor != null) {
            ConvertedAmounts(rsdMinor, eurMinor, rubMinor)
        } else {
            null
        },
        recurringId = recurringId,
        accountAmountMinor = accountAmountMinor,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}

fun Expense.toEntity() = ExpenseEntity(
    id = id,
    amountMinor = amount.minor,
    currency = amount.currency,
    categoryId = categoryId,
    accountId = accountId,
    occurredAt = occurredAt,
    localDate = localDate,
    comment = comment,
    rateRsdPerEur = rates?.rsdPerEur,
    rateRubPerEur = rates?.rubPerEur,
    rateUsdtPerEur = rates?.usdtPerEur,
    rateDate = rates?.date,
    rsdMinor = converted?.rsdMinor,
    eurMinor = converted?.eurMinor,
    rubMinor = converted?.rubMinor,
    recurringId = recurringId,
    accountAmountMinor = accountAmountMinor,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun CategoryEntity.toDomain() = Category(id, name, defaultKey, iconKey, color, parentId, sortOrder, archived)

fun Category.toEntity() = CategoryEntity(id, name, defaultKey, iconKey, color, parentId, sortOrder, archived)

fun AccountEntity.toDomain() =
    Account(id, name, type, currency, openingBalanceMinor, openingDate, defaultKey, sortOrder, archived, cardSuffix)

fun Account.toEntity() =
    AccountEntity(id, name, type, currency, openingBalanceMinor, openingDate, defaultKey, sortOrder, archived, cardSuffix)

fun BalanceAdjustmentEntity.toDomain(currency: CurrencyCode) =
    BalanceAdjustment(id, accountId, Money(amountMinor, currency), occurredAt, localDate, comment, createdAt)

fun BalanceAdjustment.toEntity() =
    BalanceAdjustmentEntity(id, accountId, amount.minor, occurredAt, localDate, comment, createdAt)

fun ExchangeRateEntity.toDomain() = ExchangeRate(date, currency, perEur, source, fetchedAt)

fun RecurringExpenseEntity.toDomain() = RecurringExpense(
    id = id,
    amount = Money(amountMinor, currency),
    categoryId = categoryId,
    accountId = accountId,
    comment = comment,
    tags = tags,
    frequency = frequency,
    interval = interval,
    dayOfMonth = dayOfMonth,
    startDate = startDate,
    endDate = endDate,
    nextRunDate = nextRunDate,
    active = active,
)

fun RecurringExpense.toEntity() = RecurringExpenseEntity(
    id = id,
    amountMinor = amount.minor,
    currency = amount.currency,
    categoryId = categoryId,
    accountId = accountId,
    comment = comment,
    tags = tags,
    frequency = frequency,
    interval = interval,
    dayOfMonth = dayOfMonth,
    startDate = startDate,
    endDate = endDate,
    nextRunDate = nextRunDate,
    active = active,
)

internal fun snapshot(rsd: BigDecimal?, rub: BigDecimal?, date: LocalDate?, usdt: BigDecimal?) =
    if (rsd != null && rub != null && date != null) RateSnapshot(rsd, rub, date, usdt) else null

private fun converted(rsd: Long?, eur: Long?, rub: Long?) =
    if (rsd != null && eur != null && rub != null) ConvertedAmounts(rsd, eur, rub) else null

fun IncomeCategoryEntity.toDomain() = IncomeCategory(id, name, defaultKey, iconKey, color, sortOrder, archived)

fun IncomeCategory.toEntity() = IncomeCategoryEntity(id, name, defaultKey, iconKey, color, sortOrder, archived)

fun IncomeEntity.toDomain() = Income(
    id = id,
    amount = Money(amountMinor, currency),
    accountId = accountId,
    categoryId = incomeCategoryId,
    occurredAt = occurredAt,
    localDate = localDate,
    comment = comment,
    rates = snapshot(rateRsdPerEur, rateRubPerEur, rateDate, rateUsdtPerEur),
    converted = converted(rsdMinor, eurMinor, rubMinor),
    accountAmountMinor = accountAmountMinor,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun Income.toEntity() = IncomeEntity(
    id = id,
    amountMinor = amount.minor,
    currency = amount.currency,
    accountId = accountId,
    incomeCategoryId = categoryId,
    occurredAt = occurredAt,
    localDate = localDate,
    comment = comment,
    rateRsdPerEur = rates?.rsdPerEur,
    rateRubPerEur = rates?.rubPerEur,
    rateUsdtPerEur = rates?.usdtPerEur,
    rateDate = rates?.date,
    rsdMinor = converted?.rsdMinor,
    eurMinor = converted?.eurMinor,
    rubMinor = converted?.rubMinor,
    accountAmountMinor = accountAmountMinor,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun RefundEntity.toDomain() = Refund(
    id = id,
    amount = Money(amountMinor, currency),
    accountId = accountId,
    expenseId = expenseId,
    categoryId = categoryId,
    occurredAt = occurredAt,
    localDate = localDate,
    comment = comment,
    rates = snapshot(rateRsdPerEur, rateRubPerEur, rateDate, rateUsdtPerEur),
    converted = converted(rsdMinor, eurMinor, rubMinor),
    accountAmountMinor = accountAmountMinor,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun Refund.toEntity() = RefundEntity(
    id = id,
    amountMinor = amount.minor,
    currency = amount.currency,
    accountId = accountId,
    expenseId = expenseId,
    categoryId = categoryId,
    occurredAt = occurredAt,
    localDate = localDate,
    comment = comment,
    rateRsdPerEur = rates?.rsdPerEur,
    rateRubPerEur = rates?.rubPerEur,
    rateUsdtPerEur = rates?.usdtPerEur,
    rateDate = rates?.date,
    rsdMinor = converted?.rsdMinor,
    eurMinor = converted?.eurMinor,
    rubMinor = converted?.rubMinor,
    accountAmountMinor = accountAmountMinor,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun TransferEntity.toDomain() = Transfer(
    id = id,
    fromAccountId = fromAccountId,
    toAccountId = toAccountId,
    fromAmount = Money(fromAmountMinor, fromCurrency),
    toAmount = Money(toAmountMinor, toCurrency),
    feeExpenseId = feeExpenseId,
    occurredAt = occurredAt,
    localDate = localDate,
    comment = comment,
    apiRates = snapshot(rateRsdPerEur, rateRubPerEur, rateDate, rateUsdtPerEur),
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun Transfer.toEntity() = TransferEntity(
    id = id,
    fromAccountId = fromAccountId,
    toAccountId = toAccountId,
    fromAmountMinor = fromAmount.minor,
    fromCurrency = fromAmount.currency,
    toAmountMinor = toAmount.minor,
    toCurrency = toAmount.currency,
    feeExpenseId = feeExpenseId,
    occurredAt = occurredAt,
    localDate = localDate,
    comment = comment,
    rateRsdPerEur = apiRates?.rsdPerEur,
    rateRubPerEur = apiRates?.rubPerEur,
    rateUsdtPerEur = apiRates?.usdtPerEur,
    rateDate = apiRates?.date,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun CapturedPurchaseEntity.toDomain() = CapturedPurchase(
    id = id,
    source = source,
    amount = Money(amountMinor, currency),
    merchant = merchant,
    merchantKey = merchantKey,
    cardSuffix = cardSuffix,
    occurredAt = occurredAt,
    notificationKey = notificationKey,
    status = CaptureStatus.valueOf(status),
    expenseId = expenseId,
    createdAt = createdAt,
    foreign = if (foreignCurrency != null && foreignAmountMinor != null) ForeignAmount(foreignCurrency, foreignAmountMinor) else null,
)

fun CapturedPurchase.toEntity() = CapturedPurchaseEntity(
    id = id,
    source = source,
    amountMinor = amount.minor,
    currency = amount.currency,
    merchant = merchant,
    merchantKey = merchantKey,
    cardSuffix = cardSuffix,
    occurredAt = occurredAt,
    notificationKey = notificationKey,
    status = status.name,
    expenseId = expenseId,
    createdAt = createdAt,
    foreignCurrency = foreign?.currency,
    foreignAmountMinor = foreign?.minor,
)

fun PersonEntity.toDomain() = Person(id, name, archived, sortOrder)

fun Person.toEntity() = PersonEntity(id, name, archived, sortOrder)

fun DebtSettlementEntity.toDomain(debtCurrency: CurrencyCode) = Settlement(
    id = id,
    accountId = accountId,
    amount = Money(amountMinor, currency),
    debtAmount = Money(debtAmountMinor, debtCurrency),
    occurredAt = occurredAt,
    localDate = localDate,
    createdAt = createdAt,
)

fun Settlement.toEntity(shareId: Long? = null, paidForMeId: Long? = null) = DebtSettlementEntity(
    id = id,
    shareId = shareId,
    paidForMeId = paidForMeId,
    accountId = accountId,
    amountMinor = amount.minor,
    currency = amount.currency,
    debtAmountMinor = debtAmount.minor,
    occurredAt = occurredAt,
    localDate = localDate,
    createdAt = createdAt,
)

fun ShareRow.toDomain(settlements: List<Settlement> = emptyList()) = ExpenseShare(
    id = share.id,
    expenseId = share.expenseId,
    personId = share.personId,
    amount = Money(share.amountMinor, expenseCurrency),
    settlements = settlements,
    createdAt = share.createdAt,
    updatedAt = share.updatedAt,
)

fun ShareRow.toDebt(settlements: List<Settlement> = emptyList()) = Debt(
    ref = DebtRef(DebtDirection.OWED_TO_ME, share.id),
    personId = share.personId,
    amount = Money(share.amountMinor, expenseCurrency),
    categoryId = expenseCategoryId,
    localDate = expenseLocalDate,
    comment = expenseComment,
    expenseAccountId = expenseAccountId,
    settlements = settlements,
)

fun ShareSettlementRow.toSettledDebt(): SettledDebt {
    val s = settlement.toDomain(shareRow.expenseCurrency)
    return SettledDebt(shareRow.toDebt(listOf(s)), s)
}

fun PaidForMeSettlementRow.toSettledDebt(): SettledDebt {
    val s = settlement.toDomain(paidForMe.currency)
    return SettledDebt(Debt.of(paidForMe.toDomain(listOf(s))), s)
}

/** Валюта доли — валюта расхода, своей колонки у доли нет. */
fun ExpenseShare.toEntity() = ExpenseShareEntity(
    id = id,
    expenseId = expenseId,
    personId = personId,
    amountMinor = amount.minor,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun PaidForMeEntity.toDomain(settlements: List<Settlement> = emptyList()) = PaidForMe(
    id = id,
    personId = personId,
    amount = Money(amountMinor, currency),
    categoryId = categoryId,
    occurredAt = occurredAt,
    localDate = localDate,
    comment = comment,
    rates = snapshot(rateRsdPerEur, rateRubPerEur, rateDate, rateUsdtPerEur),
    converted = converted(rsdMinor, eurMinor, rubMinor),
    settlements = settlements,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun PaidForMe.toEntity() = PaidForMeEntity(
    id = id,
    personId = personId,
    amountMinor = amount.minor,
    currency = amount.currency,
    categoryId = categoryId,
    occurredAt = occurredAt,
    localDate = localDate,
    comment = comment,
    rateRsdPerEur = rates?.rsdPerEur,
    rateRubPerEur = rates?.rubPerEur,
    rateUsdtPerEur = rates?.usdtPerEur,
    rateDate = rates?.date,
    rsdMinor = converted?.rsdMinor,
    eurMinor = converted?.eurMinor,
    rubMinor = converted?.rubMinor,
    createdAt = createdAt,
    updatedAt = updatedAt,
)
