package app.moneytracker.domain.model

/** Часть платежа, распределённая на один долг. */
data class DebtAllocation(
    val debt: Debt,
    /** Сколько из введённой суммы уйдёт на этот долг (в валюте счёта). */
    val accountAmount: Money,
    /** Сколько закроется по самому долгу (в валюте долга). */
    val debtAmount: Money,
    /** Остаток долга после погашения (0 — долг закроется целиком). */
    val remainingAfter: Money,
) {
    val closesDebt: Boolean get() = remainingAfter.minor == 0L
}

/** План распределения платежа по открытым долгам человека. */
data class RepaymentPlan(
    val allocations: List<DebtAllocation>,
    /** Сумма, которая реально пойдёт в погашения (в валюте счёта). */
    val applied: Money,
    /** Остаток введённой суммы, который не на что списать (например, сумма больше всего долга). */
    val unallocated: Money,
    /** Открытые долги в другой валюте без курса — пропущены при распределении. */
    val skippedWithoutRates: List<Debt> = emptyList(),
) {
    val isEmpty: Boolean get() = allocations.isEmpty()
}

/**
 * Распределяет [payment] по открытым долгам направления [direction] строго от старых к новым (FIFO).
 * Полностью влезающие долги закрываются целиком, последний — частично. Долги в другой валюте
 * пересчитываются по [rates]; если курса нет — пропускаются и попадают в [RepaymentPlan.skippedWithoutRates].
 */
fun planDebtRepayment(
    debts: List<Debt>,
    direction: DebtDirection,
    payment: Money,
    rates: RateSnapshot?,
): RepaymentPlan {
    require(payment.minor > 0) { "Payment must be positive" }
    val candidates = debts
        .filter { !it.isSettled && it.ref.direction == direction }
        .sortedWith(compareBy<Debt> { it.localDate }.thenBy { it.ref.id })

    val allocations = mutableListOf<DebtAllocation>()
    val skipped = mutableListOf<Debt>()
    var leftMinor = payment.minor

    for (debt in candidates) {
        if (leftMinor <= 0L) break
        val debtRemaining = debt.remainingAmount
        if (debtRemaining.currency == payment.currency) {
            val take = minOf(leftMinor, debtRemaining.minor)
            allocations += DebtAllocation(
                debt = debt,
                accountAmount = Money(take, payment.currency),
                debtAmount = Money(take, debtRemaining.currency),
                remainingAfter = Money(debtRemaining.minor - take, debtRemaining.currency),
            )
            leftMinor -= take
        } else {
            val needed = rates?.convertOrNull(debtRemaining, payment.currency)
            if (needed == null) {
                skipped += debt
                continue
            }
            // Чтобы сумма погашения на счёте всегда была > 0 даже для крошечного остатка в чужой валюте.
            val neededMinor = maxOf(1L, needed.minor)
            if (leftMinor >= neededMinor) {
                allocations += DebtAllocation(
                    debt = debt,
                    accountAmount = Money(neededMinor, payment.currency),
                    debtAmount = debtRemaining,
                    remainingAfter = Money.zero(debtRemaining.currency),
                )
                leftMinor -= neededMinor
            } else {
                val covered = rates.convertOrNull(Money(leftMinor, payment.currency), debtRemaining.currency)
                if (covered == null) {
                    skipped += debt
                    continue
                }
                if (covered.minor <= 0L) break
                val debtTake = minOf(covered.minor, debtRemaining.minor)
                allocations += DebtAllocation(
                    debt = debt,
                    accountAmount = Money(leftMinor, payment.currency),
                    debtAmount = Money(debtTake, debtRemaining.currency),
                    remainingAfter = Money(debtRemaining.minor - debtTake, debtRemaining.currency),
                )
                leftMinor = 0L
            }
        }
    }

    val applied = allocations.fold(Money.zero(payment.currency)) { acc, a -> acc + a.accountAmount }
    return RepaymentPlan(
        allocations = allocations,
        applied = applied,
        unallocated = payment - applied,
        skippedWithoutRates = skipped,
    )
}
