package app.moneytracker.data.io

import android.content.Context
import app.moneytracker.data.db.AppDatabase
import app.moneytracker.data.db.DefaultNames
import app.moneytracker.domain.repository.CsvImportResult
import app.moneytracker.domain.repository.DataTransfer
import app.moneytracker.domain.repository.ExchangeRateRepository
import app.moneytracker.domain.repository.JsonImportResult
import app.moneytracker.domain.repository.SettingsRepository
import app.moneytracker.domain.usecase.RunRecurringUseCase
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Импорт и экспорт. Сам ничего не делает — три независимые части:
 * [CsvTransfer] (расходы в CSV), [JsonBackup] (все данные в JSON) и [DatabaseFileBackup] (файл базы).
 */
@Singleton
class DataTransferImpl @Inject constructor(
    @ApplicationContext context: Context,
    db: AppDatabase,
    settings: SettingsRepository,
    rates: ExchangeRateRepository,
    defaultNames: DefaultNames,
    json: Json,
    clock: Clock,
    runRecurring: RunRecurringUseCase,
) : DataTransfer {

    private val csv = CsvTransfer(db, settings, rates, defaultNames, clock)
    private val jsonBackup = JsonBackup(context, db, settings, rates, json, clock, runRecurring)
    private val databaseFile = DatabaseFileBackup(context, db)

    override suspend fun exportCsv(out: OutputStream): Int = csv.exportCsv(out)
    override suspend fun importCsv(input: InputStream): CsvImportResult = csv.importCsv(input)

    override suspend fun exportJson(out: OutputStream) = jsonBackup.exportJson(out)
    override suspend fun importJson(input: InputStream): JsonImportResult = jsonBackup.importJson(input)

    override suspend fun backupDatabase(out: OutputStream) = databaseFile.backupDatabase(out)
    override suspend fun restoreDatabase(input: InputStream) = databaseFile.restoreDatabase(input)

    internal fun validateBackup(file: File) = databaseFile.validateBackup(file)

    companion object {
        val CSV_HEADER get() = CsvTransfer.HEADER
    }
}
