package app.moneytracker.data.io

import androidx.room.withTransaction
import app.moneytracker.data.db.AppDatabase
import app.moneytracker.data.db.DefaultNames
import app.moneytracker.data.db.entity.AccountEntity
import app.moneytracker.data.db.entity.CategoryEntity
import app.moneytracker.data.db.toDomain
import app.moneytracker.data.db.toEntity
import app.moneytracker.domain.model.AccountType
import app.moneytracker.domain.model.CurrencyCode
import app.moneytracker.domain.model.Expense
import app.moneytracker.domain.model.Money
import app.moneytracker.domain.model.RateSnapshot
import app.moneytracker.domain.repository.BackupFormatException
import app.moneytracker.domain.repository.BackupFormatException.Reason
import app.moneytracker.domain.repository.CsvErrorReason
import app.moneytracker.domain.repository.CsvImportResult
import app.moneytracker.domain.repository.CsvRowError
import app.moneytracker.domain.repository.ExchangeRateRepository
import app.moneytracker.domain.repository.SettingsRepository
import java.io.InputStream
import java.io.OutputStream
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Расходы в CSV и обратно — для Excel и Google Таблиц. Импорт добавляет к текущим данным, дубли пропускает.
 */
class CsvTransfer(
    private val db: AppDatabase,
    private val settings: SettingsRepository,
    private val rates: ExchangeRateRepository,
    private val defaultNames: DefaultNames,
    private val clock: Clock,
) {
    private val zone: ZoneId get() = clock.zone

    suspend fun exportCsv(out: OutputStream): Int = withContext(Dispatchers.IO) {
        val categories = db.categoryDao().getAll(true).associateBy { it.id }
        val methods = db.accountDao().getAll(true).associateBy { it.id }
        val expenses = db.expenseDao().getAll().map { it.toDomain() }
        val writer = out.bufferedWriter(Charsets.UTF_8)
        writer.write(Csv.BOM.code)
        Csv.writeRow(writer, HEADER)
        for (e in expenses) {
            val category = categories[e.categoryId]
            val parent = category?.parentId?.let(categories::get)
            Csv.writeRow(
                writer,
                listOf(
                    e.occurredAt.atZone(zone).format(CSV_DATE_TIME),
                    e.amount.amount.toPlainString(),
                    e.amount.currency.name,
                    (parent ?: category)?.let { defaultNames.resolve(it.defaultKey, it.name) },
                    if (parent != null) category?.name else null,
                    methods[e.accountId]?.let { defaultNames.resolve(it.defaultKey, it.name) },
                    e.comment,
                    e.tags.joinToString(";"),
                    e.converted?.rsdMinor?.let { Money(it, CurrencyCode.RSD).amount.toPlainString() },
                    e.converted?.eurMinor?.let { Money(it, CurrencyCode.EUR).amount.toPlainString() },
                    e.converted?.rubMinor?.let { Money(it, CurrencyCode.RUB).amount.toPlainString() },
                    e.rates?.rsdPerEur?.toPlainString(),
                    e.rates?.rubPerEur?.toPlainString(),
                    e.rates?.date?.toString(),
                    e.rates?.usdtPerEur?.toPlainString(),
                ),
            )
        }
        writer.flush()
        expenses.size
    }

    suspend fun importCsv(input: InputStream): CsvImportResult = withContext(Dispatchers.IO) {
        val rows = Csv.read(input.bufferedReader(Charsets.UTF_8))
        val header = rows.firstOrNull()?.fields?.map { it.trim().lowercase() } ?: throw BackupFormatException(Reason.NO_HEADER)
        fun col(name: String) = header.indexOf(name).takeIf { it >= 0 }
        val iDate = col("date") ?: throw BackupFormatException(Reason.NO_HEADER)
        val iAmount = col("amount") ?: throw BackupFormatException(Reason.NO_HEADER)
        val iCurrency = col("currency") ?: throw BackupFormatException(Reason.NO_HEADER)
        val iCategory = col("category") ?: throw BackupFormatException(Reason.NO_HEADER)
        val iSub = col("subcategory")
        // «payment_method» — заголовок файлов, выгруженных до появления счетов.
        val iMethod = col("account") ?: col("payment_method")
        val iComment = col("comment")
        val iTags = col("tags")
        val iRateRsd = col("rate_rsd_per_eur")
        val iRateRub = col("rate_rub_per_eur")
        val iRateDate = col("rate_date")
        // Нет в файлах, выгруженных до появления USDT.
        val iRateUsdt = col("rate_usdt_per_eur")

        val now = clock.instant()
        val currentRates = rates.current()?.snapshot
        val categories = CategoryResolver(db.categoryDao().getAll(true).toMutableList())
        val methods = db.accountDao().getAll(true).toMutableList()
        val defaultMethodId = settings.settings.first().defaultAccountId?.takeIf { id -> methods.any { it.id == id } }
            ?: methods.firstOrNull { !it.archived }?.id
            ?: methods.first().id
        val existingKeys = db.expenseDao().getAll().map { dedupeKey(it.expense.occurredAt, it.expense.amountMinor, it.expense.currency, it.expense.categoryId) }.toMutableSet()

        var imported = 0
        var duplicates = 0
        var createdMethods = 0
        var beforeOpening = 0
        // Начальная дата нового счёта — самый ранний расход из файла, иначе его же расходы не попали бы в баланс.
        val createdOpening = mutableMapOf<Long, LocalDate>()
        val errors = mutableListOf<CsvRowError>()

        db.withTransaction {
            for (row in rows.drop(1)) {
                fun get(i: Int?) = i?.let { row.fields.getOrNull(it) }?.trim().orEmpty()
                fun fail(reason: CsvErrorReason) { errors += CsvRowError(row.line, reason) }

                val occurredAt = parseDateTime(get(iDate)) ?: run { fail(CsvErrorReason.BAD_DATE); null } ?: continue
                val currency = CurrencyCode.entries.firstOrNull { it.name.equals(get(iCurrency), ignoreCase = true) }
                    ?: run { fail(CsvErrorReason.BAD_CURRENCY); null } ?: continue
                val amount = Money.parse(get(iAmount), currency)?.takeIf { it.minor > 0 }
                    ?: run { fail(CsvErrorReason.BAD_AMOUNT); null } ?: continue
                val categoryName = get(iCategory).ifEmpty { null } ?: run { fail(CsvErrorReason.MISSING_CATEGORY); null } ?: continue

                val snapshot = if (get(iRateRsd).isNotEmpty() || get(iRateRub).isNotEmpty()) {
                    val rsd = get(iRateRsd).replace(',', '.').toBigDecimalOrNull()
                    val rub = get(iRateRub).replace(',', '.').toBigDecimalOrNull()
                    val date = get(iRateDate).ifEmpty { null }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                        ?: occurredAt.atZone(zone).toLocalDate()
                    val usdtText = get(iRateUsdt)
                    val usdt = usdtText.replace(',', '.').toBigDecimalOrNull()
                    if (rsd == null || rub == null || rsd.signum() <= 0 || rub.signum() <= 0 ||
                        (usdtText.isNotEmpty() && (usdt == null || usdt.signum() <= 0))
                    ) {
                        fail(CsvErrorReason.BAD_RATE)
                        continue
                    }
                    // Расход в USDT без курса USDT в файле Expense.create сохранит без снапшота — его заполнят текущие курсы.
                    RateSnapshot(rsd, rub, date, usdt)
                } else {
                    currentRates
                }

                val categoryId = categories.resolve(categoryName, get(iSub).ifEmpty { null })

                val methodName = get(iMethod)
                val methodId = if (methodName.isEmpty()) {
                    defaultMethodId
                } else {
                    methods.firstOrNull { matches(it.name, it.defaultKey, methodName) }?.id ?: run {
                        val entity = AccountEntity(
                            id = 0,
                            name = methodName,
                            type = AccountType.CASH,
                            currency = currency,
                            openingBalanceMinor = 0,
                            openingDate = occurredAt.atZone(zone).toLocalDate(),
                            defaultKey = null,
                            sortOrder = methods.size,
                            archived = false,
                        )
                        val id = db.accountDao().upsert(entity)
                        methods += entity.copy(id = id)
                        createdOpening[id] = entity.openingDate
                        createdMethods++
                        id
                    }
                }
                createdOpening.computeIfPresent(methodId) { _, first -> minOf(first, occurredAt.atZone(zone).toLocalDate()) }

                val key = dedupeKey(occurredAt, amount.minor, currency, categoryId)
                if (!existingKeys.add(key)) {
                    duplicates++
                    continue
                }
                val expense = Expense.create(
                    amount = amount,
                    categoryId = categoryId,
                    accountId = methodId,
                    occurredAt = occurredAt,
                    zone = zone,
                    rates = snapshot,
                    now = now,
                    comment = get(iComment),
                    tags = get(iTags).split(';', ','),
                )
                db.expenseDao().insertWithTags(expense.toEntity(), expense.tags)
                imported++
                // У созданного счёта дата открытия ниже сдвинется на самый ранний расход; у существующего — нет.
                if (methodId !in createdOpening && expense.localDate < methods.first { it.id == methodId }.openingDate) beforeOpening++
            }
            createdOpening.forEach { (id, date) ->
                methods.first { it.id == id }.let { db.accountDao().upsert(it.copy(openingDate = date)) }
            }
        }
        CsvImportResult(imported, duplicates, categories.created, createdMethods, errors, beforeOpening)
    }

    /** Поиск категории по имени (и по переводу для категорий по умолчанию) с созданием недостающих. */
    private inner class CategoryResolver(private val all: MutableList<CategoryEntity>) {
        var created = 0
            private set

        suspend fun resolve(name: String, subName: String?): Long {
            val top = find(name, parentId = null) ?: create(name, parent = null)
            if (subName == null) return top.id
            return (find(subName, parentId = top.id) ?: create(subName, parent = top)).id
        }

        // Активная категория предпочтительнее архивной с тем же именем.
        private fun find(name: String, parentId: Long?) = all
            .filter { it.parentId == parentId && matches(it.name, it.defaultKey, name) }
            .minByOrNull { if (it.archived) 1 else 0 }

        private suspend fun create(name: String, parent: CategoryEntity?): CategoryEntity {
            val entity = CategoryEntity(
                id = 0,
                name = name,
                defaultKey = null,
                iconKey = parent?.iconKey ?: "more_horiz",
                color = parent?.color ?: 0xFF90A4AE.toInt(),
                parentId = parent?.id,
                sortOrder = all.count { it.parentId == parent?.id },
                archived = false,
            )
            val saved = entity.copy(id = db.categoryDao().upsert(entity))
            all += saved
            created++
            return saved
        }
    }

    private fun matches(storedName: String, defaultKey: String?, query: String): Boolean =
        storedName.equals(query, ignoreCase = true) || defaultNames.resolve(defaultKey, storedName).equals(query, ignoreCase = true)

    /** Дубль = та же минута, сумма, валюта и категория. Повторный импорт своего же экспорта ничего не добавит. */
    private fun dedupeKey(at: Instant, minor: Long, currency: CurrencyCode, categoryId: Long) =
        "${at.epochSecond / 60}|$minor|$currency|$categoryId"

    /** Понимает наш формат, ISO с часовым поясом, только дату и привычный «dd.MM.yyyy». */
    private fun parseDateTime(text: String): Instant? {
        if (text.isEmpty()) return null
        runCatching { return OffsetDateTime.parse(text).toInstant() }
        for (f in DATE_TIME_FORMATS) {
            try {
                return LocalDateTime.parse(text, f).atZone(zone).toInstant()
            } catch (_: DateTimeParseException) {
            }
        }
        for (f in DATE_FORMATS) {
            try {
                // Только дата — ставим полдень, чтобы смена пояса не сдвинула день.
                return LocalDate.parse(text, f).atTime(LocalTime.NOON).atZone(zone).toInstant()
            } catch (_: DateTimeParseException) {
            }
        }
        return null
    }

    companion object {
        val HEADER = listOf(
            "date", "amount", "currency", "category", "subcategory", "account", "comment", "tags",
            "amount_rsd", "amount_eur", "amount_rub", "rate_rsd_per_eur", "rate_rub_per_eur", "rate_date", "rate_usdt_per_eur",
        )
        private val CSV_DATE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        private val DATE_TIME_FORMATS = listOf("yyyy-MM-dd HH:mm", "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm", "yyyy-MM-dd'T'HH:mm:ss", "dd.MM.yyyy HH:mm")
            .map(DateTimeFormatter::ofPattern)
        private val DATE_FORMATS = listOf("yyyy-MM-dd", "dd.MM.yyyy").map(DateTimeFormatter::ofPattern)
    }
}
