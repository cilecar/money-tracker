package app.moneytracker.domain.model

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * Блок «Осталось до конца месяца»: доходы месяца − (расходы − возвраты) и сколько можно тратить в день.
 * Переводы и корректировки сверки сюда не входят — это не доходы и не траты.
 */
data class MonthSummary(
    val month: YearMonth,
    val income: Total,
    val spent: Total,
    /** Отрицательный — перерасход. */
    val remaining: Money,
    /** Дней до конца месяца, включая сегодня; 0 — месяц прошёл. */
    val daysLeft: Long,
    /** null — тратить уже нечего (перерасход, ноль или всё уйдёт на [upcoming]) или месяц прошёл. */
    val perDay: Money?,
    /** На какую дату посчитано; экраны берут «сегодня» отсюда — оно сменится вместе со сводкой в полночь. */
    val today: LocalDate,
    /**
     * Регулярные платежи, которые ещё спишутся до конца месяца, по текущим курсам. В [remaining] не входят —
     * это ещё не траты, — но [perDay] считается за их вычетом: иначе до дня аренды «можно тратить» завышено.
     */
    val upcoming: Total = Total(Money.zero(remaining.currency), 0),
) {
    val overspent: Boolean get() = remaining.minor < 0

    /** Что останется, когда спишутся регулярные платежи; отрицательный — на них не хватит. */
    val freeAfterUpcoming: Money get() = remaining - upcoming.total

    /** Потрачено пока меньше доходов, но предстоящие регулярные платежи остаток не покрывает. */
    val shortForUpcoming: Boolean get() = !overspent && freeAfterUpcoming.minor < 0

    /** Сумма неточная: часть операций в другой валюте без курса. */
    val withoutRates: Int get() = income.withoutRates + spent.withoutRates + upcoming.withoutRates

    companion object {
        fun of(
            month: YearMonth,
            today: LocalDate,
            currency: CurrencyCode,
            expenses: List<Expense>,
            refunds: List<Refund>,
            incomes: List<Income>,
            shares: List<ExpenseShare> = emptyList(),
            paidForMe: List<PaidForMe> = emptyList(),
            /** Шаблоны регулярных расходов — для [upcoming]; считаются только в текущем месяце. */
            recurring: List<RecurringExpense> = emptyList(),
            /** Текущие курсы: по ним пересчитываются шаблоны в другой валюте. */
            rates: RateSnapshot? = null,
        ): MonthSummary {
            fun inMonth(date: LocalDate) = YearMonth.from(date) == month
            val income = Total.of(incomes.filter { inMonth(it.localDate) }, currency)
            val spent = Total.of(Spending.items(expenses, refunds, shares, paidForMe).filter { inMonth(it.localDate) }, currency)
            val remaining = income.total - spent.total
            val daysLeft = when {
                YearMonth.from(today) == month -> ChronoUnit.DAYS.between(today, month.atEndOfMonth()) + 1
                today.isBefore(month.atDay(1)) -> month.lengthOfMonth().toLong()
                else -> 0
            }
            val upcoming = if (YearMonth.from(today) == month) upcoming(recurring, month.atEndOfMonth(), currency, rates) else Total(Money.zero(currency), 0)
            val free = remaining - upcoming.total
            // Округляем вниз: если тратить ровно столько каждый день, в остаток гарантированно уложишься.
            val perDay = if (daysLeft > 0 && remaining.minor > 0 && free.minor > 0) Money(free.minor / daysLeft, currency) else null
            return MonthSummary(month, income, spent, remaining, daysLeft, perDay, today, upcoming)
        }

        /**
         * Сумма платежей по шаблонам до [until]. Просроченные даты (шаблон ещё не отработал) тоже входят:
         * как только платёж создан, он переходит в траты, а шаблон сдвигается — дважды не посчитается.
         */
        private fun upcoming(recurring: List<RecurringExpense>, until: LocalDate, currency: CurrencyCode, rates: RateSnapshot?): Total {
            var sum = Money.zero(currency)
            var missing = 0
            for (template in recurring) {
                val count = template.occurrencesUntil(until).size
                if (count == 0) continue
                val amount = if (template.amount.currency == currency) template.amount else rates?.convertOrNull(template.amount, currency)
                if (amount == null) missing += count else sum += Money(amount.minor * count, currency)
            }
            return Total(sum, missing)
        }
    }
}
