package app.moneytracker.ui.common

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeRunTest {
    @Test
    fun `result of the block is returned`() = runTest {
        assertEquals(Result.success(7L), runCatchingNonCancellation { 7L })
    }

    /** Use case бросил (счёт успели удалить, проверка не прошла) — это ошибка сохранения, а не падение приложения. */
    @Test
    fun `failure of the block becomes a failed result`() = runTest {
        val r = runCatchingNonCancellation<Long> { throw IllegalStateException("account is gone") }
        assertTrue(r.isFailure)
        assertEquals("account is gone", r.exceptionOrNull()!!.message)
    }

    /** Отмену корутины глотать нельзя: иначе работа продолжится после закрытия экрана. */
    @Test
    fun `cancellation is rethrown`() {
        assertThrows(CancellationException::class.java) {
            kotlinx.coroutines.runBlocking { runCatchingNonCancellation<Unit> { throw CancellationException("closed") } }
        }
    }
}
