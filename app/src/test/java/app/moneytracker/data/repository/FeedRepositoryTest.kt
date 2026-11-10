package app.moneytracker.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.moneytracker.data.db.AppDatabase
import app.moneytracker.data.db.DatabaseSeeder
import app.moneytracker.domain.model.CurrencyCode
import app.moneytracker.domain.model.Expense
import app.moneytracker.domain.model.Income
import app.moneytracker.domain.model.Money
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** «Показать более ранние» в ленте: кнопка нужна, только если раньше окна есть хоть одна операция любого типа. */
@RunWith(RobolectricTestRunner::class)
class FeedRepositoryTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).addCallback(DatabaseSeeder(context)).allowMainThreadQueries().build()
    private val feed = FeedRepositoryImpl(db.feedDao())
    private val windowStart = LocalDate.of(2026, 8, 10)
    private val rsd = Money(100_00, CurrencyCode.RSD)

    private fun at(date: String) = Instant.parse("${date}T12:00:00Z")

    @After
    fun tearDown() = db.close()

    @Test
    fun `nothing earlier in an empty database or with recent operations only`() = runTest {
        assertFalse(feed.observeHasOperationsBefore(windowStart).first())
        ExpenseRepositoryImpl(db, db.expenseDao()).insert(Expense.create(rsd, 1, 1, at("2026-08-10"), ZoneOffset.UTC, null, at("2026-08-10")))
        assertFalse(feed.observeHasOperationsBefore(windowStart).first())
    }

    @Test
    fun `an older expense is found`() = runTest {
        ExpenseRepositoryImpl(db, db.expenseDao()).insert(Expense.create(rsd, 1, 1, at("2026-08-09"), ZoneOffset.UTC, null, at("2026-08-09")))
        assertTrue(feed.observeHasOperationsBefore(windowStart).first())
    }

    /** Не только расходы: в ленте есть доходы, возвраты, переводы и долги. */
    @Test
    fun `an older income is found too`() = runTest {
        IncomeRepositoryImpl(db, db.incomeDao()).insert(Income.create(rsd, 1, 1, at("2026-01-15"), ZoneOffset.UTC, null, at("2026-01-15")))
        assertTrue(feed.observeHasOperationsBefore(windowStart).first())
    }
}
