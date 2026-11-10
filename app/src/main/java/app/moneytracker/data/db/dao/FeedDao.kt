package app.moneytracker.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Запросы по всем типам операций ленты сразу. */
@Dao
abstract class FeedDao {
    /** [day] — epochDay. Корректировки сверки в ленту не входят — их не считаем. */
    @Query(
        """
        SELECT EXISTS(SELECT 1 FROM expense WHERE local_date < :day)
            OR EXISTS(SELECT 1 FROM income WHERE local_date < :day)
            OR EXISTS(SELECT 1 FROM refund WHERE local_date < :day)
            OR EXISTS(SELECT 1 FROM transfer WHERE local_date < :day)
            OR EXISTS(SELECT 1 FROM paid_for_me WHERE local_date < :day OR settled_local_date < :day)
            OR EXISTS(SELECT 1 FROM expense_share WHERE settled_local_date < :day)
        """,
    )
    abstract fun observeHasOperationsBefore(day: Long): Flow<Boolean>
}
