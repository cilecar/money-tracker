package app.moneytracker.work

import android.util.Log
import kotlinx.coroutines.CancellationException
import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker.Result
import androidx.work.WorkerParameters
import app.moneytracker.domain.repository.ReceiptRepository
import app.moneytracker.domain.usecase.LoadOutcome
import app.moneytracker.domain.usecase.LoadReceiptUseCase
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/** Догружает ожидающие чеки, когда появилась сеть. */
@HiltWorker
class ReceiptSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val receipts: ReceiptRepository,
    private val load: LoadReceiptUseCase,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = syncAll(receipts.getPendingIds(), runAttemptCount) { id ->
        try {
            load(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Логируем здесь, а не в syncAll: он тестируется чистым JUnit, где android.util.Log недоступен.
            Log.w(TAG, "Receipt $id: load failed", e)
            throw e
        }
    }

    companion object {
        /** Всего попыток, считая первую; дальше — при следующем скане или запуске приложения. */
        private const val MAX_ATTEMPTS = 5

        /**
         * Ошибка одного чека не мешает остальным: ни FAILED, ни исключение при загрузке (база занята, чек
         * разобрался во что-то, что не сохранить). Повтор — если не было сети или загрузка бросила.
         */
        internal suspend fun syncAll(pendingIds: List<Long>, runAttemptCount: Int, load: suspend (Long) -> LoadOutcome): Result {
            var retry = false
            for (id in pendingIds) {
                val outcome = try {
                    load(id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    LoadOutcome.UNAVAILABLE
                }
                if (outcome == LoadOutcome.UNAVAILABLE) retry = true
            }
            return if (retry) retryOrFail(runAttemptCount, MAX_ATTEMPTS) else Result.success()
        }

        private const val TAG = "ReceiptSync"
    }
}
