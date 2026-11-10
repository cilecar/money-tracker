package app.moneytracker.data.repository

import app.moneytracker.data.db.dao.FeedDao
import app.moneytracker.domain.repository.FeedRepository
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import javax.inject.Inject

class FeedRepositoryImpl @Inject constructor(private val dao: FeedDao) : FeedRepository {
    override fun observeHasOperationsBefore(date: LocalDate): Flow<Boolean> = dao.observeHasOperationsBefore(date.toEpochDay())
}
