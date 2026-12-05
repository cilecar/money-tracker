package app.moneytracker.ui.expenses.list

import androidx.compose.material3.AssistChip
import androidx.compose.material.icons.filled.NotificationsActive
import app.moneytracker.domain.model.TransferItem
import app.moneytracker.domain.model.DebtDirection
import app.moneytracker.domain.model.PaidForMeItem
import app.moneytracker.domain.model.SettlementItem
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.size
import app.moneytracker.domain.model.ExpenseItem
import app.moneytracker.domain.model.IncomeItem
import app.moneytracker.domain.model.Money
import app.moneytracker.domain.model.MonthSummary
import app.moneytracker.domain.model.RefundItem
import app.moneytracker.ui.common.AppSnackbarHost
import app.moneytracker.ui.common.IncomeCategoryAvatar
import app.moneytracker.ui.operations.IncomeColor
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxDefaults
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneytracker.R
import app.moneytracker.domain.model.CurrencyCode
import app.moneytracker.domain.model.DaySection
import app.moneytracker.domain.model.ExpenseDetails
import app.moneytracker.domain.model.Total
import app.moneytracker.ui.common.CategoryAvatar
import app.moneytracker.ui.common.ComingSoon
import app.moneytracker.ui.common.CurrencyMenu
import app.moneytracker.ui.common.categoryTitle
import app.moneytracker.ui.common.displayName
import app.moneytracker.ui.format.currentLocale
import app.moneytracker.ui.format.formatMoney
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpenseListScreen(
    onAdd: () -> Unit,
    onEdit: (Long) -> Unit,
    onEditIncome: (Long) -> Unit = {},
    onEditRefund: (Long) -> Unit = {},
    onEditTransfer: (Long) -> Unit = {},
    onEditPaidForMe: (Long) -> Unit = {},
    onOpenPerson: (Long) -> Unit = {},
    onPending: () -> Unit = {},
    /** Задан — экран открыт из аналитики: показываем «назад» и заголовок фильтра. */
    onBack: (() -> Unit)? = null,
    viewModel: ExpenseListViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var searching by rememberSaveable { mutableStateOf(false) }
    var filterOpen by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is ExpenseListEvent.Deleted -> scope.launch {
                    if (undo(snackbar, resources.getString(R.string.expense_deleted), resources.getString(R.string.action_undo))) viewModel.restore(event.deleted)
                }
                is ExpenseListEvent.PaidForMeDeleted -> scope.launch {
                    if (undo(snackbar, resources.getString(R.string.paid_for_me_deleted), resources.getString(R.string.action_undo))) viewModel.restore(event.paidForMe)
                }
                is ExpenseListEvent.IncomeDeleted -> scope.launch {
                    if (undo(snackbar, resources.getString(R.string.income_deleted), resources.getString(R.string.action_undo))) viewModel.restore(event.income)
                }
                is ExpenseListEvent.TransferDeleted -> scope.launch {
                    if (undo(snackbar, resources.getString(R.string.transfer_deleted), resources.getString(R.string.action_undo))) viewModel.restore(event.transfer, event.fee)
                }
                is ExpenseListEvent.RefundDeleted -> scope.launch {
                    if (undo(snackbar, resources.getString(R.string.refund_deleted), resources.getString(R.string.action_undo))) viewModel.restore(event.refund)
                }
            }
        }
    }

    Scaffold(
        topBar = {
            if (searching) {
                SearchBar(
                    query = query,
                    onQuery = viewModel::setQuery,
                    onClose = {
                        searching = false
                        viewModel.setQuery("")
                    },
                )
            } else {
                TopAppBar(
                    title = { Text(state.title ?: stringResource(R.string.nav_expenses), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = {
                        if (onBack != null) {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_close))
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { searching = true }) {
                            Icon(Icons.Default.Search, contentDescription = stringResource(R.string.action_search))
                        }
                        IconButton(onClick = { filterOpen = true }) {
                            BadgedBox(badge = { if (state.filter.activeCount > 0) Badge { Text("${state.filter.activeCount}") } }) {
                                Icon(Icons.Default.FilterList, contentDescription = stringResource(R.string.action_filter))
                            }
                        }
                        CurrencyMenu(state.displayCurrency, viewModel::setDisplayCurrency)
                    },
                )
            }
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onAdd) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.expense_new))
            }
        },
        snackbarHost = { AppSnackbarHost(snackbar) },
    ) { padding ->
        if (state.loading) return@Scaffold
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 88.dp),
        ) {
            if (state.pendingCaptures > 0 && onBack == null) {
                item(key = "pending") {
                    AssistChip(
                        onClick = onPending,
                        label = { Text(stringResource(R.string.capture_pending_chip, state.pendingCaptures)) },
                        leadingIcon = { Icon(Icons.Default.NotificationsActive, null) },
                        modifier = Modifier.padding(start = 16.dp, top = 8.dp),
                    )
                }
            }
            item(key = "summary") {
                SummaryCard(state, onClearFilter = viewModel::clearFilter)
            }
            if (state.sections.isEmpty()) {
                item(key = "empty") {
                    ComingSoon(
                        stringResource(
                            when {
                                state.filteredTotal != null -> R.string.expenses_not_found
                                // Операции есть, но раньше окна ленты — «пока нет расходов» было бы неправдой.
                                state.hasEarlier -> R.string.expenses_empty_recent
                                else -> R.string.expenses_empty
                            },
                        ),
                        Modifier.padding(top = 48.dp),
                    )
                }
            }
            state.sections.forEach { section ->
                stickyHeader(key = "day-${section.date}") { DayHeader(section, state.today) }
                items(section.items, key = { it.key }) { item ->
                    when (item) {
                        // С погашенной (даже частично) долей не смахнуть: сначала отменить погашение в карточке человека.
                        is ExpenseItem -> if (item.details.shares.any { it.hasSettlements }) {
                            ExpenseRow(item.details, state.displayCurrency, onClick = { onEdit(item.details.expense.id) })
                        } else {
                            SwipeToDelete(onDelete = { viewModel.delete(item.details.expense.id) }) {
                                ExpenseRow(item.details, state.displayCurrency, onClick = { onEdit(item.details.expense.id) })
                            }
                        }
                        is IncomeItem -> SwipeToDelete(onDelete = { viewModel.deleteIncome(item.income.id) }) {
                            IncomeRow(item, state.displayCurrency, onClick = { onEditIncome(item.income.id) })
                        }
                        is RefundItem -> SwipeToDelete(onDelete = { viewModel.deleteRefund(item.refund.id) }) {
                            RefundRow(item, state.displayCurrency, onClick = { onEditRefund(item.refund.id) })
                        }
                        is TransferItem -> SwipeToDelete(onDelete = { viewModel.deleteTransfer(item.transfer.id) }) {
                            TransferRow(item, onClick = { onEditTransfer(item.transfer.id) })
                        }
                        // Погашенную не смахнуть: удаление вернуло бы деньги на счёт. Сначала отменить погашение.
                        is PaidForMeItem -> if (item.paidForMe.hasSettlements) {
                            PaidForMeRow(item, state.displayCurrency, onClick = { onEditPaidForMe(item.paidForMe.id) })
                        } else {
                            SwipeToDelete(onDelete = { viewModel.deletePaidForMe(item.paidForMe.id) }) {
                                PaidForMeRow(item, state.displayCurrency, onClick = { onEditPaidForMe(item.paidForMe.id) })
                            }
                        }
                        // Погашение отменяется на карточке человека — свайпом его не удалить.
                        is SettlementItem -> SettlementRow(item, onClick = { onOpenPerson(item.debt.personId) })
                    }
                }
            }
            if (state.hasEarlier) {
                item(key = "earlier") {
                    TextButton(onClick = viewModel::showEarlier, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text(stringResource(R.string.expenses_show_earlier))
                    }
                }
            }
        }
    }

    if (filterOpen) {
        FilterSheet(
            state = state,
            onApply = {
                viewModel.setFilter(it)
                filterOpen = false
            },
            onDismiss = { filterOpen = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchBar(query: String, onQuery: (String) -> Unit, onClose: () -> Unit) {
    TopAppBar(
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_close))
            }
        },
        title = {
            TextField(
                value = query,
                onValueChange = onQuery,
                placeholder = { Text(stringResource(R.string.search_hint)) },
                singleLine = true,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQuery("") }) { Icon(Icons.Default.Close, stringResource(R.string.action_clear)) }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        },
    )
}


@Composable
private fun SummaryCard(state: ExpenseListUiState, onClearFilter: () -> Unit) {
    val locale = currentLocale()
    Card(Modifier.fillMaxWidth().padding(16.dp)) {
        Column(Modifier.padding(16.dp)) {
            val filtered = state.filteredTotal
            if (filtered != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        pluralStringResource(R.plurals.expenses_found, state.filteredCount, state.filteredCount),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.weight(1f),
                    )
                    InputChip(
                        selected = false,
                        onClick = onClearFilter,
                        label = { Text(stringResource(R.string.filter_reset)) },
                        trailingIcon = { Icon(Icons.Default.Close, null) },
                    )
                }
                TotalText(filtered)
                state.filteredIncome?.takeIf { !it.total.isZero || it.withoutRates > 0 }?.let {
                    Text(
                        stringResource(R.string.summary_income_line, formatMoney(it.total, locale)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = IncomeColor,
                    )
                }
            } else {
                val monthName = state.month.month.getDisplayName(TextStyle.FULL_STANDALONE, locale)
                    .replaceFirstChar { it.titlecase(locale) }
                Text(monthName, style = MaterialTheme.typography.labelLarge)
                state.monthSummary?.let { MonthSummaryBlock(it) }
            }
        }
    }
}

@Composable
private fun TotalText(total: Total) {
    val locale = currentLocale()
    Text(formatMoney(total.total, locale), style = MaterialTheme.typography.headlineMedium)
    if (total.withoutRates > 0) {
        Text(
            pluralStringResource(R.plurals.expenses_without_rates, total.withoutRates, total.withoutRates),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun DayHeader(section: DaySection, today: LocalDate) {
    val locale = currentLocale()
    val label = when (section.date) {
        today -> stringResource(R.string.day_today)
        today.minusDays(1) -> stringResource(R.string.day_yesterday)
        else -> section.date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale))
            .replaceFirstChar { it.titlecase(locale) }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        Text(
            formatMoney(section.total.total, locale) + if (section.total.withoutRates > 0) " +?" else "",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ExpenseRow(item: ExpenseDetails, displayCurrency: CurrencyCode, onClick: () -> Unit) {
    val locale = currentLocale()
    val e = item.expense
    val time = e.occurredAt.atZone(ZoneId.systemDefault()).toLocalTime()
        .format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
    val details = listOfNotNull(
        time,
        item.account?.displayName(),
        e.comment,
        e.tags.takeIf { it.isNotEmpty() }?.joinToString(" ") { "#$it" },
    ).joinToString(" · ")

    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = { CategoryAvatar(item.category) },
        headlineContent = { Text(categoryTitle(item.category, item.parentCategory), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(details, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            Column(horizontalAlignment = Alignment.End) {
                Text(formatMoney(e.amount, locale), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                // Крупно — сколько списано (как в банке), ниже — моя доля: она и идёт в итоги.
                item.myShare?.let { Text(stringResource(R.string.expense_my_share, formatMoney(it, locale)), style = MaterialTheme.typography.bodySmall) }
                if (e.amount.currency != displayCurrency) {
                    Text(
                        e.amountIn(displayCurrency)?.let { formatMoney(it, locale, approx = true) } ?: stringResource(R.string.expense_no_rate_short),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeToDelete(onDelete: () -> Unit, content: @Composable () -> Unit) {
    // Не rememberSwipeToDismissBoxState: он saveable, и LazyColumn хранит «смахнуто» по ключу строки.
    // После «Отменить» запись возвращается с тем же id, получает это состояние и тут же удаляется снова.
    val density = LocalDensity.current
    val threshold = SwipeToDismissBoxDefaults.positionalThreshold
    val state = remember { SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled, density, positionalThreshold = threshold) }
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = false,
        onDismiss = { if (it == SwipeToDismissBoxValue.EndToStart) onDelete() },
        backgroundContent = {
            val color by animateColorAsState(
                if (state.targetValue == SwipeToDismissBoxValue.EndToStart) MaterialTheme.colorScheme.errorContainer else Color.Transparent,
                label = "swipe",
            )
            Box(
                Modifier.fillMaxSize().background(color).padding(horizontal = 24.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete), tint = MaterialTheme.colorScheme.onErrorContainer)
            }
        },
    ) {
        Box(Modifier.background(ListItemDefaults.containerColor)) { content() }
    }
}

/** Snackbar «Удалено · Отменить»; предыдущий закрываем — «Отменить» относится к последнему удалению. */
private suspend fun undo(snackbar: SnackbarHostState, message: String, action: String): Boolean {
    snackbar.currentSnackbarData?.dismiss()
    return snackbar.showSnackbar(message = message, actionLabel = action, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed
}

@Composable
private fun MonthSummaryBlock(s: MonthSummary) {
    val locale = currentLocale()
    TotalText(s.spent)
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.summary_income), style = MaterialTheme.typography.labelMedium)
            Text(formatMoney(s.income.total, locale), style = MaterialTheme.typography.titleMedium, color = IncomeColor)
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.summary_left), style = MaterialTheme.typography.labelMedium)
            Text(
                formatMoney(s.remaining, locale, approx = s.withoutRates > 0),
                style = MaterialTheme.typography.titleMedium,
                color = if (s.overspent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
    // Регулярные платежи, которые ещё спишутся: «в день» ниже посчитано уже за их вычетом.
    if (s.upcoming.total.minor > 0 || s.upcoming.withoutRates > 0) {
        Text(
            stringResource(R.string.summary_upcoming, formatMoney(s.upcoming.total, locale, approx = s.upcoming.withoutRates > 0)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    val perDay = s.perDay
    val short = s.overspent || s.shortForUpcoming
    Text(
        when {
            s.overspent -> stringResource(R.string.summary_overspent)
            s.shortForUpcoming -> stringResource(R.string.summary_short_for_upcoming, formatMoney(-s.freeAfterUpcoming, locale))
            perDay != null -> pluralStringResource(R.plurals.summary_per_day, s.daysLeft.toInt(), formatMoney(perDay, locale), s.daysLeft.toInt())
            else -> ""
        },
        style = MaterialTheme.typography.bodySmall,
        color = if (short) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun IncomeRow(item: IncomeItem, displayCurrency: CurrencyCode, onClick: () -> Unit) {
    val i = item.income
    OperationRow(
        avatar = { IncomeCategoryAvatar(item.category) },
        title = item.category?.displayName() ?: stringResource(R.string.operation_income),
        details = listOfNotNull(time(i.occurredAt), item.account?.displayName(), i.comment),
        amount = i.amount,
        converted = i.amountIn(displayCurrency).takeIf { i.amount.currency != displayCurrency },
        showConverted = i.amount.currency != displayCurrency,
        positive = true,
        onClick = onClick,
    )
}

@Composable
private fun RefundRow(item: RefundItem, displayCurrency: CurrencyCode, onClick: () -> Unit) {
    val r = item.refund
    OperationRow(
        avatar = { CategoryAvatar(item.category) },
        title = stringResource(R.string.refund_title, categoryTitle(item.category, item.parentCategory)),
        details = listOfNotNull(time(r.occurredAt), item.account?.displayName(), r.comment),
        amount = r.amount,
        converted = r.amountIn(displayCurrency),
        showConverted = r.amount.currency != displayCurrency,
        positive = true,
        onClick = onClick,
    )
}

@Composable
private fun time(at: java.time.Instant): String =
    at.atZone(ZoneId.systemDefault()).toLocalTime().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(currentLocale()))

@Composable
private fun OperationRow(
    avatar: @Composable () -> Unit,
    title: String,
    details: List<String>,
    amount: Money,
    converted: Money?,
    showConverted: Boolean,
    positive: Boolean,
    onClick: () -> Unit,
) {
    val locale = currentLocale()
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = avatar,
        headlineContent = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(details.joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    (if (positive) "+" else "") + formatMoney(amount, locale),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (positive) IncomeColor else MaterialTheme.colorScheme.onSurface,
                )
                if (showConverted) {
                    Text(
                        converted?.let { formatMoney(it, locale, approx = true) } ?: stringResource(R.string.expense_no_rate_short),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
    )
}

/** «Карта → Наличные», справа списание и зачисление (при обмене — в обеих валютах). */
@Composable
private fun TransferRow(item: TransferItem, onClick: () -> Unit) {
    val locale = currentLocale()
    val t = item.transfer
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = {
            Icon(
                Icons.Default.SwapHoriz,
                contentDescription = null,
                modifier = Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer).padding(8.dp),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        },
        headlineContent = {
            Text(
                "${item.from?.displayName() ?: "—"} → ${item.to?.displayName() ?: "—"}",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        supportingContent = {
            Text(listOfNotNull(stringResource(R.string.operation_transfer), time(t.occurredAt), t.comment).joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis)
        },
        trailingContent = {
            Column(horizontalAlignment = Alignment.End) {
                Text(formatMoney(t.fromAmount, locale), style = MaterialTheme.typography.titleMedium)
                if (t.isExchange) Text("→ " + formatMoney(t.toAmount, locale), style = MaterialTheme.typography.bodySmall)
            }
        },
    )
}

/** «За меня заплатили»: как расход, только вместо счёта — кто заплатил. */
@Composable
private fun PaidForMeRow(item: PaidForMeItem, displayCurrency: CurrencyCode, onClick: () -> Unit) {
    val p = item.paidForMe
    OperationRow(
        avatar = { CategoryAvatar(item.category) },
        title = categoryTitle(item.category, item.parentCategory),
        details = listOfNotNull(stringResource(R.string.paid_for_me_by, item.person?.name ?: "—"), time(p.occurredAt), p.comment),
        amount = p.amount,
        converted = p.amountIn(displayCurrency),
        showConverted = p.amount.currency != displayCurrency,
        positive = false,
        onClick = onClick,
    )
}

/** Погашение: деньги пришли на счёт («+») или ушли с него. */
@Composable
private fun SettlementRow(item: SettlementItem, onClick: () -> Unit) {
    val incoming = item.debt.ref.direction == DebtDirection.OWED_TO_ME
    OperationRow(
        avatar = {
            Icon(
                Icons.Default.Handshake,
                contentDescription = null,
                modifier = Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer).padding(8.dp),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        },
        title = stringResource(if (incoming) R.string.debt_settled_in else R.string.debt_settled_out),
        details = listOfNotNull(item.person?.name, time(item.settlement.occurredAt), item.account?.displayName(), item.debt.comment),
        amount = item.settlement.amount,
        converted = null,
        showConverted = false,
        positive = incoming,
        onClick = onClick,
    )
}
