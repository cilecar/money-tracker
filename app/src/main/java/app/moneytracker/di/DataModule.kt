package app.moneytracker.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import app.moneytracker.data.db.AppDatabase
import app.moneytracker.data.db.DatabaseSeeder
import app.moneytracker.data.db.dao.BudgetDao
import app.moneytracker.data.db.dao.CaptureDao
import app.moneytracker.data.db.dao.CategoryDao
import app.moneytracker.data.db.dao.ExchangeRateDao
import app.moneytracker.data.db.dao.DebtDao
import app.moneytracker.data.db.dao.ExpenseDao
import app.moneytracker.data.db.dao.FeedDao
import app.moneytracker.data.db.dao.PersonDao
import app.moneytracker.data.db.dao.IncomeCategoryDao
import app.moneytracker.data.db.dao.IncomeDao
import app.moneytracker.data.db.dao.RefundDao
import app.moneytracker.data.db.dao.AccountDao
import app.moneytracker.data.db.dao.RecurringDao
import app.moneytracker.data.db.dao.ReceiptDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DataModule {

    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.NAME)
            .addCallback(DatabaseSeeder(context))
            .addMigrations(*AppDatabase.MIGRATIONS)
            .build()

    @Provides fun expenseDao(db: AppDatabase): ExpenseDao = db.expenseDao()
    @Provides fun categoryDao(db: AppDatabase): CategoryDao = db.categoryDao()
    @Provides fun accountDao(db: AppDatabase): AccountDao = db.accountDao()
    @Provides fun incomeDao(db: AppDatabase): IncomeDao = db.incomeDao()
    @Provides fun refundDao(db: AppDatabase): RefundDao = db.refundDao()
    @Provides fun incomeCategoryDao(db: AppDatabase): IncomeCategoryDao = db.incomeCategoryDao()
    @Provides fun captureDao(db: AppDatabase): CaptureDao = db.captureDao()
    @Provides fun exchangeRateDao(db: AppDatabase): ExchangeRateDao = db.exchangeRateDao()
    @Provides fun budgetDao(db: AppDatabase): BudgetDao = db.budgetDao()
    @Provides fun recurringDao(db: AppDatabase): RecurringDao = db.recurringDao()
    @Provides fun personDao(db: AppDatabase): PersonDao = db.personDao()
    @Provides fun debtDao(db: AppDatabase): DebtDao = db.debtDao()
    @Provides fun receiptDao(db: AppDatabase): ReceiptDao = db.receiptDao()
    @Provides fun feedDao(db: AppDatabase): FeedDao = db.feedDao()

    @Provides
    @Singleton
    fun settingsDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            // Файл повреждён (прерванная запись) — начинаем с настроек по умолчанию, а не падаем при запуске.
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        ) { context.preferencesDataStoreFile("settings") }

    /**
     * Clock через DI: в тестах подменяем на фиксированное время.
     * Не синглтон — чтобы смена часового пояса в системе подхватывалась без перезапуска.
     */
    @Provides
    fun clock(): Clock = Clock.systemDefaultZone()
}
