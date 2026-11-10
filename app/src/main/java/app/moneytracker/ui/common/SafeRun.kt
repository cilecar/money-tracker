package app.moneytracker.ui.common

import kotlinx.coroutines.CancellationException

/**
 * Для сохранений из viewModelScope: исключение из use case (счёт или категорию успели удалить, проверка в домене
 * не прошла) становится неудачным результатом, а не падением приложения. Отмена корутины пробрасывается —
 * её глотать нельзя.
 */
suspend fun <T> runCatchingNonCancellation(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}
