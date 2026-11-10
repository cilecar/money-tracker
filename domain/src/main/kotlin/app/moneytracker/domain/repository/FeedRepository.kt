package app.moneytracker.domain.repository

import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** Лента операций целиком, по всем типам сразу — то, чего нет у репозиториев отдельных типов. */
interface FeedRepository {
    /**
     * Есть ли в ленте что-нибудь раньше [date]: расходы, доходы, возвраты, переводы, «за меня заплатили»
     * и погашения долгов (по дате погашения). Нужна кнопке «Показать более ранние».
     */
    fun observeHasOperationsBefore(date: LocalDate): Flow<Boolean>
}
