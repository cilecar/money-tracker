package app.moneytracker.data.io

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.withTransaction
import app.moneytracker.data.db.AppDatabase
import app.moneytracker.data.db.DefaultData
import app.moneytracker.data.db.entity.AccountEntity
import app.moneytracker.data.db.entity.ArticleEntity
import app.moneytracker.data.db.entity.BalanceAdjustmentEntity
import app.moneytracker.data.db.entity.BudgetAlertEntity
import app.moneytracker.data.db.entity.BudgetEntity
import app.moneytracker.data.db.entity.CategoryEntity
import app.moneytracker.data.db.entity.ChainEntity
import app.moneytracker.data.db.entity.ExchangeRateEntity
import app.moneytracker.data.db.entity.IncomeCategoryEntity
import app.moneytracker.data.db.entity.MerchantRuleEntity
import app.moneytracker.data.db.entity.PersonEntity
import app.moneytracker.data.db.entity.ProductEntity
import app.moneytracker.data.db.entity.ReceiptEntity
import app.moneytracker.data.db.entity.ReceiptItemEntity
import app.moneytracker.data.db.entity.RecurringExpenseEntity
import app.moneytracker.data.db.entity.StoreEntity
import app.moneytracker.data.db.toDomain
import app.moneytracker.data.db.toEntity
import app.moneytracker.domain.model.AccountType
import app.moneytracker.domain.model.CurrencyCode
import app.moneytracker.domain.model.Expense
import app.moneytracker.domain.model.ExpenseShare
import app.moneytracker.domain.model.Frequency
import app.moneytracker.domain.model.Income
import app.moneytracker.domain.model.Money
import app.moneytracker.domain.model.PaidForMe
import app.moneytracker.domain.model.RateSnapshot
import app.moneytracker.domain.model.RateSource
import app.moneytracker.domain.model.RecurringExpense
import app.moneytracker.domain.model.Refund
import app.moneytracker.domain.model.Settlement
import app.moneytracker.domain.model.ShareInput
import app.moneytracker.domain.model.ThemeMode
import app.moneytracker.domain.model.Transfer
import app.moneytracker.domain.model.validateShares
import app.moneytracker.domain.receipt.ItemUnit
import app.moneytracker.domain.receipt.ReceiptStatus
import app.moneytracker.domain.repository.BackupFormatException
import app.moneytracker.domain.repository.BackupFormatException.Reason
import app.moneytracker.domain.repository.ExchangeRateRepository
import app.moneytracker.domain.repository.JsonImportResult
import app.moneytracker.domain.repository.SettingsRepository
import app.moneytracker.domain.usecase.RunRecurringUseCase
import java.io.InputStream
import java.io.OutputStream
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Все данные одним JSON: экспорт и восстановление с заменой. Файл сначала целиком разбирается и проверяется,
 * база меняется только после этого — битый файл не оставит приложение пустым.
 */
class JsonBackup(
    private val context: Context,
    private val db: AppDatabase,
    private val settings: SettingsRepository,
    private val rates: ExchangeRateRepository,
    private val json: Json,
    private val clock: Clock,
    private val runRecurring: RunRecurringUseCase,
) {

    suspend fun exportJson(out: OutputStream) = withContext(Dispatchers.IO) {
        val s = settings.settings.first()
        val m = db.maintenanceDao()
        // Все чтения — в одной транзакции: иначе запись между запросами (новая категория и расход в ней,
        // регулярный платёж) даст файл, где расход ссылается на категорию, которой в файле нет.
        val dto = db.withTransaction {
            val allSettlements = db.debtDao().getAllSettlements()
            val settlementsByShare = allSettlements.groupBy { it.shareId }
            val settlementsByPaid = allSettlements.groupBy { it.paidForMeId }
            BackupDto(
                format = BackupDto.FORMAT,
                version = BackupDto.VERSION,
                exportedAt = clock.instant().toString(),
                settings = SettingsDto(s.inputCurrency.name, s.displayCurrency.name, s.defaultAccountId, s.themeMode.name, s.dynamicColor, s.receiptsEnabled),
                categories = db.categoryDao().getAll(true).map {
                    CategoryDto(it.id, it.name, it.defaultKey, it.iconKey, it.color, it.parentId, it.sortOrder, it.archived)
                },
                accounts = db.accountDao().getAll(true).map {
                    AccountDto(
                        it.id, it.name, it.type.name, it.currency.name, it.openingBalanceMinor, it.openingDate.toString(),
                        it.defaultKey, it.sortOrder, it.archived, it.cardSuffix,
                    )
                },
                expenses = db.expenseDao().getAll().map { it.toDomain() }.map { e ->
                    ExpenseDto(
                        id = e.id,
                        amountMinor = e.amount.minor,
                        currency = e.amount.currency.name,
                        categoryId = e.categoryId,
                        accountId = e.accountId,
                        occurredAt = e.occurredAt.toString(),
                        localDate = e.localDate.toString(),
                        comment = e.comment,
                        tags = e.tags,
                        rates = e.rates?.toDto(),
                        amountRsdMinor = e.converted?.rsdMinor,
                        amountEurMinor = e.converted?.eurMinor,
                        amountRubMinor = e.converted?.rubMinor,
                        recurringId = e.recurringId,
                        accountAmountMinor = e.accountAmountMinor,
                        createdAt = e.createdAt.toString(),
                        updatedAt = e.updatedAt.toString(),
                    )
                },
                budgets = db.budgetDao().getAll().map { BudgetDto(it.id, it.categoryId, it.limitMinor, it.currency.name) },
                budgetAlerts = m.allBudgetAlerts().map { BudgetAlertDto(it.budgetId, it.yearMonth, it.level) },
                recurring = m.allRecurring().map {
                    RecurringDto(
                        it.id, it.amountMinor, it.currency.name, it.categoryId, it.accountId, it.comment, it.tags,
                        it.frequency.name, it.interval, it.dayOfMonth, it.startDate.toString(), it.endDate?.toString(),
                        it.nextRunDate.toString(), it.active,
                    )
                },
                merchantRules = db.captureDao().allRules().map { MerchantRuleDto(it.merchantKey, it.categoryId, it.updatedAt.toString()) },
                exchangeRates = m.allRates().map {
                    RateDto(it.date.toString(), it.currency.name, it.source.name, it.perEur.toPlainString(), it.fetchedAt.toString())
                },
                balanceAdjustments = m.allAdjustments().map {
                    BalanceAdjustmentDto(it.id, it.accountId, it.amountMinor, it.occurredAt.toString(), it.localDate.toString(), it.comment, it.createdAt.toString())
                },
                incomeCategories = db.incomeCategoryDao().getAll(true).map {
                    IncomeCategoryDto(it.id, it.name, it.defaultKey, it.iconKey, it.color, it.sortOrder, it.archived)
                },
                incomes = db.incomeDao().getAll().map { it.toDomain() }.map { i ->
                    IncomeDto(
                        i.id, i.amount.minor, i.amount.currency.name, i.accountId, i.categoryId, i.occurredAt.toString(), i.localDate.toString(),
                        i.comment, i.rates?.toDto(), i.accountAmountMinor, i.createdAt.toString(), i.updatedAt.toString(),
                    )
                },
                refunds = db.refundDao().getAll().map { it.toDomain() }.map { r ->
                    RefundDto(
                        r.id, r.amount.minor, r.amount.currency.name, r.accountId, r.expenseId, r.categoryId, r.occurredAt.toString(),
                        r.localDate.toString(), r.comment, r.rates?.toDto(), r.accountAmountMinor, r.createdAt.toString(), r.updatedAt.toString(),
                    )
                },
                transfers = db.transferDao().getAll().map { it.toDomain() }.map { t ->
                    TransferDto(
                        t.id, t.fromAccountId, t.toAccountId, t.fromAmount.minor, t.fromAmount.currency.name, t.toAmount.minor,
                        t.toAmount.currency.name, t.feeExpenseId, t.occurredAt.toString(), t.localDate.toString(), t.comment,
                        t.apiRates?.toDto(), t.createdAt.toString(), t.updatedAt.toString(),
                    )
                },
                persons = db.personDao().getAll().map { PersonDto(it.id, it.name, it.archived, it.sortOrder) },
                expenseShares = db.debtDao().getAllShares().map { share ->
                    ExpenseShareDto(
                        id = share.id,
                        expenseId = share.expenseId,
                        personId = share.personId,
                        amountMinor = share.amountMinor,
                        settlements = settlementsByShare[share.id].orEmpty().map { it.toDto() },
                        createdAt = share.createdAt.toString(),
                        updatedAt = share.updatedAt.toString(),
                    )
                },
                paidForMe = db.debtDao().getAllPaidForMe().map { entity ->
                    val p = entity.toDomain()
                    PaidForMeDto(
                        id = p.id,
                        personId = p.personId,
                        amountMinor = p.amount.minor,
                        currency = p.amount.currency.name,
                        categoryId = p.categoryId,
                        occurredAt = p.occurredAt.toString(),
                        localDate = p.localDate.toString(),
                        comment = p.comment,
                        rates = p.rates?.toDto(),
                        settlements = settlementsByPaid[p.id].orEmpty().map { it.toDto() },
                        createdAt = p.createdAt.toString(),
                        updatedAt = p.updatedAt.toString(),
                    )
                },
                chains = db.receiptDao().allChains().map { ChainDto(it.id, it.taxId, it.officialName, it.shortName, it.defaultCategoryId) },
                stores = db.receiptDao().allStores().map { StoreDto(it.id, it.chainId, it.locationCode, it.locationName, it.address, it.city) },
                receipts = db.receiptDao().allReceipts().map {
                    ReceiptDto(
                        it.id, it.invoiceNumber, it.url, it.totalMinor, it.issuedAt.toString(), it.storeId, it.expenseId, it.status.name,
                        it.error, it.journal, it.createdAt.toString(),
                    )
                },
                receiptItems = db.receiptDao().allItems().map {
                    ReceiptItemDto(it.id, it.receiptId, it.position, it.rawName, it.quantityMilli, it.unitPriceMinor, it.totalMinor, it.vatRate, it.articleId)
                },
                articles = db.receiptDao().allArticles().map { ArticleDto(it.id, it.chainId, it.code, it.name, it.unit.name, it.productId) },
                products = db.receiptDao().allProducts().map { ProductDto(it.id, it.name, it.unit.name) },
            )
        }
        out.write(json.encodeToString(BackupDto.serializer(), dto).toByteArray(Charsets.UTF_8))
        out.flush()
    }

    suspend fun importJson(input: InputStream): JsonImportResult = withContext(Dispatchers.IO) {
        val dto = try {
            json.decodeFromString(BackupDto.serializer(), input.readBytes().decodeToString())
        } catch (e: SerializationException) {
            throw BackupFormatException(Reason.NOT_A_BACKUP, e)
        } catch (e: IllegalArgumentException) {
            throw BackupFormatException(Reason.NOT_A_BACKUP, e)
        }
        if (dto.format != BackupDto.FORMAT) throw BackupFormatException(Reason.NOT_A_BACKUP)
        if (dto.version > BackupDto.VERSION) throw BackupFormatException(Reason.NEWER_VERSION)

        // Сначала всё разбираем и проверяем, и только потом трогаем базу:
        // битый файл не должен оставить пользователя с пустым приложением.
        val parsed = try {
            parse(dto)
        } catch (e: BackupFormatException) {
            throw e
        } catch (e: Exception) {
            throw BackupFormatException(Reason.INCONSISTENT, e)
        }

        try {
            // Под замком регулярных платежей: запуск, начатый до импорта, иначе дописал бы расходы
            // по старым шаблонам и сдвинул бы даты у новых с тем же id.
            runRecurring.exclusive {
                db.withTransaction {
                    db.maintenanceDao().deleteAll()
                    // Родители раньше подкатегорий — из-за внешнего ключа parent_id.
                    parsed.categories.sortedBy { if (it.parentId == null) 0 else 1 }.forEach { db.categoryDao().upsert(it) }
                    parsed.methods.forEach { db.accountDao().upsert(it) }
                    parsed.adjustments.forEach { db.accountDao().insertAdjustment(it) }
                    parsed.incomeCategories.forEach { db.incomeCategoryDao().upsert(it) }
                    parsed.incomes.forEach { db.incomeDao().insert(it.toEntity()) }
                    parsed.recurring.forEach { db.recurringDao().upsert(it) }
                    parsed.expenses.forEach { db.expenseDao().insertWithTags(it.toEntity(), it.tags) }
                    parsed.refunds.forEach { db.refundDao().insert(it.toEntity()) }
                    parsed.transfers.forEach { db.transferDao().upsert(it.toEntity()) }
                    parsed.persons.forEach { db.personDao().upsert(it) }
                    db.debtDao().insertShares(parsed.shares.map { it.toEntity() })
                    parsed.paidForMe.forEach { db.debtDao().insertPaidForMe(it.toEntity()) }
                    val settlementEntities = parsed.shares.flatMap { share -> share.settlements.map { it.toEntity(shareId = share.id) } } +
                        parsed.paidForMe.flatMap { p -> p.settlements.map { it.toEntity(paidForMeId = p.id) } }
                    if (settlementEntities.isNotEmpty()) db.debtDao().insertSettlements(settlementEntities)
                    parsed.merchantRules.forEach { db.captureDao().saveRule(it) }
                    // Чеки — после категорий и расходов, на которые ссылаются.
                    parsed.receipts.chains.forEach { db.receiptDao().insertChain(it) }
                    parsed.receipts.stores.forEach { db.receiptDao().insertStore(it) }
                    parsed.receipts.products.forEach { db.receiptDao().insertProduct(it) }
                    parsed.receipts.articles.forEach { db.receiptDao().insertArticle(it) }
                    parsed.receipts.receipts.forEach { db.receiptDao().insertReceipt(it) }
                    db.receiptDao().insertItems(parsed.receipts.items)
                    parsed.budgets.forEach { db.budgetDao().save(it) }
                    parsed.alerts.forEach { db.budgetDao().insertAlert(it) }
                    if (parsed.rates.isNotEmpty()) db.exchangeRateDao().upsert(parsed.rates)
                }
            }
        } catch (e: SQLiteConstraintException) {
            // Известные нарушения ловит parse(); это страховка: транзакция откатилась, данные целы,
            // и пользователь видит «файл несогласован», а не падение приложения.
            throw BackupFormatException(Reason.INCONSISTENT, e)
        }

        dto.settings.let { s ->
            CurrencyCode.entries.firstOrNull { it.name == s.inputCurrency }?.let { settings.setInputCurrency(it) }
            CurrencyCode.DISPLAY.firstOrNull { it.name == s.displayCurrency }?.let { settings.setDisplayCurrency(it) }
            ThemeMode.entries.firstOrNull { it.name == s.themeMode }?.let { settings.setThemeMode(it) }
            settings.setDynamicColor(s.dynamicColor)
            settings.setReceiptsEnabled(s.receiptsEnabled)
            settings.setDefaultAccount(s.defaultAccountId?.takeIf { id -> parsed.methods.any { it.id == id } })
        }
        JsonImportResult(parsed.expenses.size, parsed.categories.size, parsed.methods.size, parsed.budgets.size, parsed.recurring.size)
    }

    private class Parsed(
        val categories: List<CategoryEntity>,
        val methods: List<AccountEntity>,
        val expenses: List<Expense>,
        val budgets: List<BudgetEntity>,
        val alerts: List<BudgetAlertEntity>,
        val recurring: List<RecurringExpenseEntity>,
        val rates: List<ExchangeRateEntity>,
        val adjustments: List<BalanceAdjustmentEntity>,
        val incomeCategories: List<IncomeCategoryEntity>,
        val incomes: List<Income>,
        val refunds: List<Refund>,
        val transfers: List<Transfer>,
        val merchantRules: List<MerchantRuleEntity>,
        val persons: List<PersonEntity>,
        val shares: List<ExpenseShare>,
        val paidForMe: List<PaidForMe>,
        val receipts: ParsedReceipts,
    )

    private class ParsedReceipts(
        val chains: List<ChainEntity>,
        val stores: List<StoreEntity>,
        val products: List<ProductEntity>,
        val articles: List<ArticleEntity>,
        val receipts: List<ReceiptEntity>,
        val items: List<ReceiptItemEntity>,
    )

    /** Чеки и цены v4: каждая ссылка — на запись из файла, единица артикула — как у его продукта. */
    private fun parseReceipts(dto: BackupDto, categoryIds: Set<Any>, expenseIds: Set<Long>): ParsedReceipts {
        fun unique(ids: List<Any>) = ids.toSet().also { if (it.size != ids.size) inconsistent() }
        val chains = dto.chains.map {
            if (it.defaultCategoryId != null && it.defaultCategoryId !in categoryIds) inconsistent()
            ChainEntity(it.id, it.taxId, it.officialName, it.shortName, it.defaultCategoryId)
        }
        val chainIds = unique(chains.map { it.id })
        unique(chains.map { it.taxId })
        val stores = dto.stores.map {
            if (it.chainId !in chainIds) inconsistent()
            StoreEntity(it.id, it.chainId, it.locationCode, it.locationName, it.address, it.city)
        }
        val storeIds = unique(stores.map { it.id })
        unique(stores.map { it.chainId to it.locationCode })
        val products = dto.products.map { ProductEntity(it.id, it.name.trim().ifEmpty { inconsistent() }, ItemUnit.valueOf(it.unit)) }
        val productUnit = products.associate { it.id to it.unit }
        unique(products.map { it.id })
        val articles = dto.articles.map {
            val unit = ItemUnit.valueOf(it.unit)
            if (it.chainId !in chainIds || productUnit[it.productId] != unit) inconsistent()
            ArticleEntity(it.id, it.chainId, it.code, it.name, unit, it.productId)
        }
        val articleIds = unique(articles.map { it.id })
        unique(articles.map { it.chainId to it.code })
        val receipts = dto.receipts.map {
            if (it.storeId != null && it.storeId !in storeIds) inconsistent()
            if (it.expenseId != null && it.expenseId !in expenseIds) inconsistent()
            ReceiptEntity(
                it.id, it.invoiceNumber, it.url, it.totalMinor, Instant.parse(it.issuedAt), it.storeId, it.expenseId,
                ReceiptStatus.valueOf(it.status), it.error, it.journal, Instant.parse(it.createdAt),
            )
        }
        val receiptIds = unique(receipts.map { it.id })
        unique(receipts.map { it.invoiceNumber })
        unique(receipts.mapNotNull { it.expenseId })
        val items = dto.receiptItems.map {
            if (it.receiptId !in receiptIds || (it.articleId != null && it.articleId !in articleIds)) inconsistent()
            ReceiptItemEntity(it.id, it.receiptId, it.position, it.rawName, it.quantityMilli, it.unitPriceMinor, it.totalMinor, it.vatRate, it.articleId)
        }
        unique(items.map { it.id })
        return ParsedReceipts(chains, stores, products, articles, receipts, items)
    }

    private fun parse(dto: BackupDto): Parsed {
        fun currency(code: String) = CurrencyCode.valueOf(code)
        // Повтор id не дошёл бы до проверок ниже: upsert молча склеил бы записи, а insert упал бы на PRIMARY KEY.
        fun unique(ids: List<Any>) = ids.toSet().also { if (it.size != ids.size) inconsistent() }
        // Нулевой курс — деление на ноль при пересчёте, отрицательная сумма — отрицательные итоги.
        fun positive(n: Long) = n.also { if (it <= 0) inconsistent() }
        fun positive(n: BigDecimal) = n.also { if (it.signum() <= 0) inconsistent() }

        val categories = dto.categories.map {
            CategoryEntity(it.id, it.name, it.defaultKey, it.iconKey, it.color, it.parentId, it.sortOrder, it.archived)
        }
        val categoryIds = unique(categories.map { it.id })
        categories.forEach { c ->
            val parentId = c.parentId ?: return@forEach
            val parent = categories.firstOrNull { it.id == parentId } ?: inconsistent()
            if (parent.parentId != null) inconsistent()
        }
        val today = LocalDate.now(clock)
        val methods = dto.accounts.map { a ->
            val own = dto.expenses.filter { it.accountId == a.id }
            AccountEntity(
                id = a.id,
                name = a.name,
                type = AccountType.valueOf(a.type),
                // Файл версии 1: как миграция 1→2 — самая частая валюта расходов счёта, затем регулярных, иначе RSD.
                currency = a.currency?.let(::currency)
                    ?: own.groupingBy { it.currency }.eachCount().maxByOrNull { it.value }?.key?.let(::currency)
                    ?: dto.recurring.firstOrNull { it.accountId == a.id }?.currency?.let(::currency)
                    ?: CurrencyCode.RSD,
                openingBalanceMinor = a.openingBalanceMinor,
                openingDate = a.openingDate?.let(LocalDate::parse) ?: own.minOfOrNull { LocalDate.parse(it.localDate) } ?: today,
                defaultKey = a.defaultKey,
                sortOrder = a.sortOrder,
                archived = a.archived,
                cardSuffix = a.cardSuffix,
            )
        }
        val methodIds = unique(methods.map { it.id })
        if (categories.none { !it.archived } || methods.none { !it.archived }) inconsistent()

        val recurring = dto.recurring.map {
            if (it.categoryId !in categoryIds || it.accountId !in methodIds) inconsistent()
            // Через доменную модель: её require (interval >= 1, день 1..31) срабатывает здесь, при импорте,
            // а не при каждом чтении шаблона после него.
            RecurringExpense(
                id = it.id,
                amount = Money(positive(it.amountMinor), currency(it.currency)),
                categoryId = it.categoryId,
                accountId = it.accountId,
                comment = it.comment,
                tags = it.tags,
                frequency = Frequency.valueOf(it.frequency),
                interval = it.interval,
                dayOfMonth = it.dayOfMonth,
                startDate = LocalDate.parse(it.startDate),
                endDate = it.endDate?.let(LocalDate::parse),
                nextRunDate = LocalDate.parse(it.nextRunDate),
                active = it.active,
            ).toEntity()
        }
        val recurringIds = unique(recurring.map { it.id })

        val expenses = dto.expenses.map {
            if (it.categoryId !in categoryIds || it.accountId !in methodIds) inconsistent()
            val amount = Money(positive(it.amountMinor), currency(it.currency))
            // Сумма в USDT со снапшотом без курса USDT — несогласованный файл: convertAll бросит, импорт откажет.
            val snapshot = it.rates?.toSnapshot()
            Expense(
                id = it.id,
                amount = amount,
                categoryId = it.categoryId,
                accountId = it.accountId,
                occurredAt = Instant.parse(it.occurredAt),
                localDate = LocalDate.parse(it.localDate),
                comment = it.comment,
                tags = Expense.normalizeTags(it.tags),
                rates = snapshot,
                // Пересчитываем по снапшоту, а не доверяем полям файла: так суммы гарантированно согласованы.
                converted = snapshot?.convertAll(amount),
                recurringId = it.recurringId?.takeIf { id -> id in recurringIds },
                accountAmountMinor = it.accountAmountMinor,
                createdAt = Instant.parse(it.createdAt),
                updatedAt = Instant.parse(it.updatedAt),
            )
        }
        unique(expenses.map { it.id })
        val budgets = dto.budgets.map {
            if (it.categoryId !in categoryIds) inconsistent()
            BudgetEntity(it.id, it.categoryId, positive(it.limitMinor), currency(it.currency))
        }
        val budgetIds = unique(budgets.map { it.id })
        // Бюджет на категорию один: второй BudgetDao.save слил бы с первым, и его отметки упали бы на внешнем ключе.
        unique(budgets.map { it.categoryId })
        val alerts = dto.budgetAlerts.filter { it.budgetId in budgetIds }.map {
            YearMonth.parse(it.yearMonth)
            BudgetAlertEntity(it.budgetId, it.yearMonth, it.level)
        }
        val rates = dto.exchangeRates.map {
            ExchangeRateEntity(LocalDate.parse(it.date), currency(it.currency), RateSource.valueOf(it.source), positive(BigDecimal(it.perEur)), Instant.parse(it.fetchedAt))
        }
        val adjustments = dto.balanceAdjustments.map {
            if (it.accountId !in methodIds) inconsistent()
            BalanceAdjustmentEntity(it.id, it.accountId, it.amountMinor, Instant.parse(it.occurredAt), LocalDate.parse(it.localDate), it.comment, Instant.parse(it.createdAt))
        }
        unique(adjustments.map { it.id })

        // Файл без категорий доходов (до их появления) — создаём набор по умолчанию.
        val incomeCategories = dto.incomeCategories.map {
            IncomeCategoryEntity(it.id, it.name, it.defaultKey, it.iconKey, it.color, it.sortOrder, it.archived)
        }.ifEmpty {
            DefaultData.incomeCategories.mapIndexed { i, c -> IncomeCategoryEntity(i + 1L, context.getString(c.nameRes), c.key, c.iconKey, c.color, i, false) }
        }
        val incomeCategoryIds = unique(incomeCategories.map { it.id })
        if (incomeCategories.none { !it.archived }) inconsistent()
        val expenseIds = expenses.map { it.id }.toSet()
        val incomes = dto.incomes.map {
            if (it.accountId !in methodIds || it.categoryId !in incomeCategoryIds) inconsistent()
            val amount = Money(positive(it.amountMinor), currency(it.currency))
            val snapshot = it.rates?.toSnapshot()
            Income(
                id = it.id, amount = amount, accountId = it.accountId, categoryId = it.categoryId,
                occurredAt = Instant.parse(it.occurredAt), localDate = LocalDate.parse(it.localDate), comment = it.comment,
                rates = snapshot, converted = snapshot?.convertAll(amount), accountAmountMinor = it.accountAmountMinor,
                createdAt = Instant.parse(it.createdAt), updatedAt = Instant.parse(it.updatedAt),
            )
        }
        unique(incomes.map { it.id })
        val refunds = dto.refunds.map {
            if (it.accountId !in methodIds || it.categoryId !in categoryIds) inconsistent()
            val amount = Money(positive(it.amountMinor), currency(it.currency))
            val snapshot = it.rates?.toSnapshot()
            Refund(
                id = it.id, amount = amount, accountId = it.accountId,
                expenseId = it.expenseId?.takeIf { id -> id in expenseIds }, categoryId = it.categoryId,
                occurredAt = Instant.parse(it.occurredAt), localDate = LocalDate.parse(it.localDate), comment = it.comment,
                rates = snapshot, converted = snapshot?.convertAll(amount), accountAmountMinor = it.accountAmountMinor,
                createdAt = Instant.parse(it.createdAt), updatedAt = Instant.parse(it.updatedAt),
            )
        }
        unique(refunds.map { it.id })
        val accountCurrency = methods.associate { it.id to it.currency }
        val transfers = dto.transfers.map {
            if (it.fromAccountId !in methodIds || it.toAccountId !in methodIds || it.fromAccountId == it.toAccountId) inconsistent()
            val fromAmount = Money(positive(it.fromAmountMinor), currency(it.fromCurrency))
            val toAmount = Money(positive(it.toAmountMinor), currency(it.toCurrency))
            // Суммы перевода обязаны быть в валютах своих счетов — на этом держится баланс.
            if (fromAmount.currency != accountCurrency[it.fromAccountId] || toAmount.currency != accountCurrency[it.toAccountId]) inconsistent()
            Transfer(
                id = it.id, fromAccountId = it.fromAccountId, toAccountId = it.toAccountId, fromAmount = fromAmount, toAmount = toAmount,
                feeExpenseId = it.feeExpenseId?.takeIf { id -> id in expenseIds },
                occurredAt = Instant.parse(it.occurredAt), localDate = LocalDate.parse(it.localDate), comment = it.comment,
                apiRates = it.apiRates?.toSnapshot(), createdAt = Instant.parse(it.createdAt), updatedAt = Instant.parse(it.updatedAt),
            )
        }
        unique(transfers.map { it.id })
        // Правило на категорию, которой в файле нет, просто пропускаем: это подсказка, а не данные.
        val merchantRules = dto.merchantRules.filter { it.categoryId in categoryIds }.map {
            MerchantRuleEntity(it.merchantKey, it.categoryId, Instant.parse(it.updatedAt))
        }

        // Пустое имя приложение не даёт ввести — в файле это порча.
        val persons = dto.persons.map { PersonEntity(it.id, it.name.trim().ifEmpty { inconsistent() }, it.archived, it.sortOrder) }
        val personIds = unique(persons.map { it.id })
        // Погашение — в валюте своего счёта: на этом держится баланс; сумма погашений не больше самого долга.
        fun parseSettlements(list: List<DebtSettlementDto>, legacy: SettlementDto?, debtAmount: Money): List<Settlement> {
            val result = when {
                list.isNotEmpty() -> list.map { s ->
                    if (s.accountId !in methodIds || currency(s.currency) != accountCurrency[s.accountId]) inconsistent()
                    val occurred = Instant.parse(s.occurredAt)
                    Settlement(
                        id = s.id,
                        accountId = s.accountId,
                        amount = Money(positive(s.amountMinor), currency(s.currency)),
                        debtAmount = Money(positive(s.debtAmountMinor), debtAmount.currency),
                        occurredAt = occurred,
                        localDate = LocalDate.parse(s.localDate),
                        createdAt = s.createdAt?.let(Instant::parse) ?: occurred,
                    )
                }
                legacy != null -> {
                    if (legacy.accountId !in methodIds || currency(legacy.currency) != accountCurrency[legacy.accountId]) inconsistent()
                    val occurred = Instant.parse(legacy.occurredAt)
                    listOf(
                        Settlement(
                            id = 0,
                            accountId = legacy.accountId,
                            amount = Money(positive(legacy.amountMinor), currency(legacy.currency)),
                            debtAmount = debtAmount,
                            occurredAt = occurred,
                            localDate = LocalDate.parse(legacy.localDate),
                            createdAt = occurred,
                        ),
                    )
                }
                else -> emptyList()
            }
            if (result.sumOf { it.debtAmount.minor } > debtAmount.minor) inconsistent()
            return result
        }
        val expensesById = expenses.associateBy { it.id }
        val shares = dto.expenseShares.map {
            val expense = expensesById[it.expenseId] ?: inconsistent()
            if (it.personId !in personIds) inconsistent()
            val amount = Money(positive(it.amountMinor), expense.amount.currency)
            ExpenseShare(
                id = it.id, expenseId = it.expenseId, personId = it.personId,
                amount = amount, settlements = parseSettlements(it.settlements, it.settlement, amount),
                createdAt = Instant.parse(it.createdAt), updatedAt = Instant.parse(it.updatedAt),
            )
        }
        unique(shares.map { it.id })
        // Те же правила, что при сохранении расхода: один человек на расход, сумма долей не больше расхода.
        shares.groupBy { it.expenseId }.forEach { (expenseId, list) ->
            if (validateShares(expensesById.getValue(expenseId).amount, list.map { ShareInput(it.personId, it.amount) }) != null) inconsistent()
        }
        val paidForMe = dto.paidForMe.map {
            if (it.personId !in personIds || it.categoryId !in categoryIds) inconsistent()
            val amount = Money(positive(it.amountMinor), currency(it.currency))
            val snapshot = it.rates?.toSnapshot()
            PaidForMe(
                id = it.id, personId = it.personId, amount = amount, categoryId = it.categoryId,
                occurredAt = Instant.parse(it.occurredAt), localDate = LocalDate.parse(it.localDate), comment = it.comment,
                rates = snapshot, converted = snapshot?.convertAll(amount), settlements = parseSettlements(it.settlements, it.settlement, amount),
                createdAt = Instant.parse(it.createdAt), updatedAt = Instant.parse(it.updatedAt),
            )
        }
        unique(paidForMe.map { it.id })
        val explicitSettlementIds = (shares.flatMap { it.settlements } + paidForMe.flatMap { it.settlements }).map { it.id }.filter { it != 0L }
        unique(explicitSettlementIds)
        return Parsed(
            categories, methods, expenses, budgets, alerts, recurring, rates, adjustments, incomeCategories, incomes, refunds, transfers,
            merchantRules, persons, shares, paidForMe, parseReceipts(dto, categoryIds, expenses.map { it.id }.toSet()),
        )
    }

    private fun inconsistent(): Nothing = throw BackupFormatException(Reason.INCONSISTENT)

    private fun RateSnapshot.toDto() =
        RatesDto(rsdPerEur.toPlainString(), rubPerEur.toPlainString(), date.toString(), usdtPerEur?.toPlainString())

    private fun app.moneytracker.data.db.entity.DebtSettlementEntity.toDto() = DebtSettlementDto(
        id = id,
        accountId = accountId,
        amountMinor = amountMinor,
        currency = currency.name,
        debtAmountMinor = debtAmountMinor,
        occurredAt = occurredAt.toString(),
        localDate = localDate.toString(),
        createdAt = createdAt.toString(),
    )

    private fun RatesDto.toSnapshot() =
        RateSnapshot(BigDecimal(rsdPerEur), BigDecimal(rubPerEur), LocalDate.parse(date), usdtPerEur?.let(::BigDecimal))
}
