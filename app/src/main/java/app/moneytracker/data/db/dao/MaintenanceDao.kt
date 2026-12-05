package app.moneytracker.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import app.moneytracker.data.db.entity.BalanceAdjustmentEntity
import app.moneytracker.data.db.entity.BudgetAlertEntity
import app.moneytracker.data.db.entity.ExchangeRateEntity
import app.moneytracker.data.db.entity.RecurringExpenseEntity

/** Операции над всей базой для импорта/экспорта. */
@Dao
abstract class MaintenanceDao {
    @Query("SELECT * FROM recurring_expense") abstract suspend fun allRecurring(): List<RecurringExpenseEntity>
    @Query("SELECT * FROM exchange_rate") abstract suspend fun allRates(): List<ExchangeRateEntity>
    @Query("SELECT * FROM budget_alert") abstract suspend fun allBudgetAlerts(): List<BudgetAlertEntity>
    @Query("SELECT * FROM balance_adjustment") abstract suspend fun allAdjustments(): List<BalanceAdjustmentEntity>

    // Порядок важен из-за внешних ключей: сначала ссылающиеся таблицы, потом справочники.
    @Query("DELETE FROM debt_settlement") abstract suspend fun deleteDebtSettlements()
    @Query("DELETE FROM expense_share") abstract suspend fun deleteExpenseShares()
    @Query("DELETE FROM paid_for_me") abstract suspend fun deletePaidForMe()
    @Query("DELETE FROM person") abstract suspend fun deletePersons()
    @Query("DELETE FROM transfer") abstract suspend fun deleteTransfers()
    @Query("DELETE FROM captured_purchase") abstract suspend fun deleteCaptures()
    @Query("DELETE FROM merchant_rule") abstract suspend fun deleteMerchantRules()
    @Query("DELETE FROM refund") abstract suspend fun deleteRefunds()
    @Query("DELETE FROM income") abstract suspend fun deleteIncomes()
    @Query("DELETE FROM balance_adjustment") abstract suspend fun deleteAdjustments()
    @Query("DELETE FROM income_category") abstract suspend fun deleteIncomeCategories()
    @Query("DELETE FROM expense_tag") abstract suspend fun deleteExpenseTags()
    @Query("DELETE FROM expense") abstract suspend fun deleteExpenses()
    @Query("DELETE FROM tag") abstract suspend fun deleteTags()
    @Query("DELETE FROM budget_alert") abstract suspend fun deleteBudgetAlerts()
    @Query("DELETE FROM budget") abstract suspend fun deleteBudgets()
    @Query("DELETE FROM recurring_expense") abstract suspend fun deleteRecurring()
    @Query("DELETE FROM category WHERE parent_id IS NOT NULL") abstract suspend fun deleteSubcategories()
    @Query("DELETE FROM category") abstract suspend fun deleteCategories()
    @Query("DELETE FROM account") abstract suspend fun deleteAccounts()
    @Query("DELETE FROM exchange_rate") abstract suspend fun deleteRates()
    @Query("DELETE FROM receipt_item") abstract suspend fun deleteReceiptItems()
    @Query("DELETE FROM receipt") abstract suspend fun deleteReceipts()
    @Query("DELETE FROM article") abstract suspend fun deleteArticles()
    @Query("DELETE FROM product") abstract suspend fun deleteProducts()
    @Query("DELETE FROM store") abstract suspend fun deleteStores()
    @Query("DELETE FROM chain") abstract suspend fun deleteChains()

    open suspend fun deleteAll() {
        // Чеки ссылаются на расходы, точки и категории — уходят первыми.
        deleteReceiptItems()
        deleteReceipts()
        deleteArticles()
        deleteProducts()
        deleteStores()
        deleteChains()
        deleteDebtSettlements()
        deleteExpenseShares()
        deletePaidForMe()
        deletePersons()
        deleteCaptures()
        deleteMerchantRules()
        deleteTransfers()
        deleteRefunds()
        deleteIncomes()
        deleteAdjustments()
        deleteExpenseTags()
        deleteExpenses()
        deleteTags()
        deleteBudgetAlerts()
        deleteBudgets()
        deleteRecurring()
        deleteSubcategories()
        deleteCategories()
        deleteIncomeCategories()
        deleteAccounts()
        deleteRates()
    }
}
