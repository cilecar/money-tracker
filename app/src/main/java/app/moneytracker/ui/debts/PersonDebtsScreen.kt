package app.moneytracker.ui.debts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneytracker.R
import app.moneytracker.domain.model.Debt
import app.moneytracker.domain.model.DebtAllocation
import app.moneytracker.domain.model.DebtDirection
import app.moneytracker.domain.model.Money
import app.moneytracker.ui.common.CategoryAvatar
import app.moneytracker.ui.common.categoryTitle
import app.moneytracker.ui.expenses.edit.NewPersonDialog
import app.moneytracker.ui.expenses.edit.parseShareAmount
import app.moneytracker.ui.format.currentLocale
import app.moneytracker.ui.format.formatDate
import app.moneytracker.ui.format.formatMoney
import app.moneytracker.ui.operations.AccountChips
import app.moneytracker.ui.operations.DateTimeRow
import app.moneytracker.ui.operations.IncomeColor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonDebtsScreen(onBack: () -> Unit, viewModel: PersonDebtsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var menuOpen by remember { mutableStateOf(false) }
    var renameOpen by rememberSaveable { mutableStateOf(false) }
    var settledOpen by rememberSaveable { mutableStateOf(false) }
    var settleByAmountOpen by rememberSaveable { mutableStateOf(false) }
    // Ключи, а не сами долги: диалог переживает поворот экрана и сам закрывается, если долг исчез из списка.
    var settlingKey by rememberSaveable { mutableStateOf<String?>(null) }
    var unsettlingKey by rememberSaveable { mutableStateOf<String?>(null) }
    val person = state.person
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(person?.name.orEmpty()) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_close)) } },
                actions = {
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, contentDescription = null) }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.person_rename)) }, onClick = {
                            menuOpen = false
                            renameOpen = true
                        })
                        val archived = person?.archived == true
                        DropdownMenuItem(
                            text = { Text(stringResource(if (archived) R.string.person_unarchive else R.string.person_archive)) },
                            onClick = {
                                menuOpen = false
                                viewModel.setArchived(!archived)
                            },
                        )
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding)) {
            if (state.open.isNotEmpty() && state.accounts.isNotEmpty()) {
                item(key = "settle-by-amount") {
                    FilledTonalButton(
                        onClick = { settleByAmountOpen = true },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text(stringResource(R.string.debt_settle_by_amount))
                    }
                }
            }
            if (state.open.isEmpty()) {
                item(key = "empty") { Text(stringResource(R.string.person_no_open_debts), Modifier.padding(16.dp)) }
            }
            items(state.open, key = { "o-${it.debt.ref}" }) { row ->
                DebtListItem(row, trailingAction = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (row.debt.hasSettlements) {
                            IconButton(onClick = { unsettlingKey = row.debt.ref.toString() }) {
                                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = stringResource(R.string.debt_unsettle))
                            }
                        }
                        TextButton(onClick = { settlingKey = row.debt.ref.toString() }) { Text(stringResource(R.string.debt_settle)) }
                    }
                })
            }
            if (state.settled.isNotEmpty()) {
                item(key = "settled-header") {
                    ListItem(
                        modifier = Modifier.clickable { settledOpen = !settledOpen },
                        headlineContent = { Text(stringResource(R.string.person_settled_debts, state.settled.size)) },
                        trailingContent = { Icon(if (settledOpen) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null) },
                    )
                }
                if (settledOpen) {
                    items(state.settled, key = { "s-${it.debt.ref}" }) { row ->
                        DebtListItem(row, trailingAction = {
                            TextButton(onClick = { unsettlingKey = row.debt.ref.toString() }) { Text(stringResource(R.string.debt_unsettle)) }
                        })
                    }
                }
            }
        }
    }
    if (renameOpen && person != null) {
        NewPersonDialog(
            initial = person.name,
            onConfirm = {
                viewModel.rename(it)
                renameOpen = false
            },
            onDismiss = { renameOpen = false },
        )
    }
    if (settleByAmountOpen && state.open.isNotEmpty()) {
        SettleByAmountDialog(state, viewModel, onDismiss = { settleByAmountOpen = false })
    }
    state.open.firstOrNull { it.debt.ref.toString() == settlingKey }?.let { row ->
        SettleDialog(row.debt, state, viewModel, onDismiss = { settlingKey = null })
    }
    (state.open + state.settled).firstOrNull { it.debt.ref.toString() == unsettlingKey && it.debt.hasSettlements }?.let { row ->
        UnsettleDialog(row.debt, viewModel, onDismiss = { unsettlingKey = null })
    }
}

/** «Ужин, 12 окт — должен тебе 1000 RSD» / «Кино — ты должен 400 RSD»; у погашенного или частичного — детали погашений. */
@Composable
private fun DebtListItem(row: DebtRow, trailingAction: @Composable () -> Unit) {
    val locale = currentLocale()
    val d = row.debt
    val owed = d.ref.direction == DebtDirection.OWED_TO_ME
    val direction = stringResource(if (owed) R.string.debts_owes_you else R.string.debts_you_owe)
    val amountText = if (d.isPartiallySettled) {
        stringResource(R.string.debt_remaining_of, formatMoney(d.remainingAmount, locale), formatMoney(d.amount, locale))
    } else {
        formatMoney(d.amount, locale)
    }
    val settledLine = when {
        d.settlements.isEmpty() -> null
        d.settlements.size == 1 -> {
            val s = d.settlements.single()
            stringResource(R.string.debt_settled_on, formatDate(s.localDate, locale), formatMoney(s.amount, locale))
        }
        else -> {
            val last = d.settlements.maxBy { it.occurredAt }
            val count = pluralStringResource(R.plurals.debt_settled_payments, d.settlements.size, d.settlements.size)
            stringResource(R.string.debt_settled_on, formatDate(last.localDate, locale), count)
        }
    }
    ListItem(
        leadingContent = { CategoryAvatar(row.category) },
        headlineContent = { Text(listOfNotNull(d.comment, categoryTitle(row.category, row.parentCategory)).first()) },
        supportingContent = {
            Column {
                Text(
                    listOf(formatDate(d.localDate, locale), "$direction $amountText").joinToString(" · "),
                    color = if (owed) IncomeColor else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                settledLine?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        },
        trailingContent = trailingAction,
    )
}

/** Погашение открытых долгов человека на введённую сумму (FIFO, с живым предпросмотром). */
@Composable
private fun SettleByAmountDialog(state: PersonDebtsUiState, viewModel: PersonDebtsViewModel, onDismiss: () -> Unit) {
    val locale = currentLocale()
    val bothDirections = state.hasOpenOwedToMe && state.hasOpenIOwe
    val initialDirection = if (state.hasOpenOwedToMe) DebtDirection.OWED_TO_ME else DebtDirection.I_OWE
    var direction by rememberSaveable { mutableStateOf(initialDirection) }
    // Если долги в выбранном направлении кончились, переключаемся на оставшееся.
    val effectiveDirection = when {
        direction == DebtDirection.OWED_TO_ME && !state.hasOpenOwedToMe && state.hasOpenIOwe -> DebtDirection.I_OWE
        direction == DebtDirection.I_OWE && !state.hasOpenIOwe && state.hasOpenOwedToMe -> DebtDirection.OWED_TO_ME
        else -> direction
    }
    val initialAccount = remember(effectiveDirection) { state.defaultAccountFor(effectiveDirection) }
    var accountId by rememberSaveable { mutableStateOf(initialAccount?.id) }
    val account = state.accounts.firstOrNull { it.id == accountId } ?: initialAccount
    var amountText by rememberSaveable { mutableStateOf("") }
    var dateTime by rememberSaveable { mutableStateOf(viewModel.now()) }
    var invalid by rememberSaveable { mutableStateOf(false) }

    val plan = state.previewRepayment(effectiveDirection, account, amountText)
    val rowsByRef = remember(state.open) { state.open.associateBy { it.debt.ref } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.debt_settle_by_amount)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (bothDirections) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = effectiveDirection == DebtDirection.OWED_TO_ME,
                            onClick = {
                                direction = DebtDirection.OWED_TO_ME
                                accountId = state.defaultAccountFor(DebtDirection.OWED_TO_ME)?.id
                            },
                            label = { Text(stringResource(R.string.debt_settle_by_amount_in)) },
                        )
                        FilterChip(
                            selected = effectiveDirection == DebtDirection.I_OWE,
                            onClick = {
                                direction = DebtDirection.I_OWE
                                accountId = state.defaultAccountFor(DebtDirection.I_OWE)?.id
                            },
                            label = { Text(stringResource(R.string.debt_settle_by_amount_out)) },
                        )
                    }
                }
                AccountChips(state.accounts, account?.id) { a ->
                    accountId = a.id
                }
                OutlinedTextField(
                    value = amountText,
                    onValueChange = {
                        amountText = it
                        invalid = false
                    },
                    label = { Text(stringResource(R.string.debt_settle_amount)) },
                    suffix = { Text(account?.currency?.name.orEmpty()) },
                    isError = invalid,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                if (plan != null) {
                    if (plan.isEmpty) {
                        Text(
                            stringResource(R.string.debt_settle_by_amount_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            stringResource(R.string.debt_settle_by_amount_preview),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            plan.allocations.forEach { alloc ->
                                AllocationPreviewRow(alloc, rowsByRef[alloc.debt.ref], locale)
                            }
                        }
                        if (plan.unallocated.minor > 0) {
                            Text(
                                stringResource(
                                    R.string.debt_settle_by_amount_unallocated,
                                    formatMoney(plan.unallocated, locale),
                                    formatMoney(plan.applied, locale),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    if (plan.skippedWithoutRates.isNotEmpty()) {
                        Text(
                            stringResource(R.string.debt_settle_by_amount_no_rates, plan.skippedWithoutRates.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                DateTimeRow(dateTime, onDate = { dateTime = dateTime.with(it) }, onTime = { dateTime = dateTime.with(it) })
            }
        },
        confirmButton = {
            TextButton(
                enabled = account != null && plan != null && !plan.isEmpty,
                onClick = {
                    val a = account ?: return@TextButton
                    if (viewModel.settleByAmount(effectiveDirection, a, amountText, dateTime)) onDismiss() else invalid = true
                },
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun AllocationPreviewRow(alloc: DebtAllocation, row: DebtRow?, locale: java.util.Locale) {
    val title = listOfNotNull(
        alloc.debt.comment,
        row?.let { categoryTitle(it.category, it.parentCategory) },
    ).firstOrNull().orEmpty()
    val status = if (alloc.closesDebt) {
        stringResource(R.string.debt_settle_by_amount_closes)
    } else {
        stringResource(R.string.debt_settle_by_amount_remaining, formatMoney(alloc.remainingAfter, locale))
    }
    val crossCurrency = alloc.accountAmount.currency != alloc.debtAmount.currency
    val amountInfo = if (crossCurrency) {
        "${formatMoney(alloc.debtAmount, locale)} (${formatMoney(alloc.accountAmount, locale)})"
    } else {
        formatMoney(alloc.debtAmount, locale)
    }
    Column {
        Text(
            listOfNotNull(title.takeIf { it.isNotEmpty() }, formatDate(alloc.debt.localDate, locale)).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            "$amountInfo · $status",
            style = MaterialTheme.typography.bodySmall,
            color = if (alloc.closesDebt) IncomeColor else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Счёт, сумма в его валюте, дата — для погашения одного долга (целиком или частично). */
@Composable
private fun SettleDialog(debt: Debt, state: PersonDebtsUiState, viewModel: PersonDebtsViewModel, onDismiss: () -> Unit) {
    val locale = currentLocale()
    // rememberSaveable: введённое не должно пропасть при повороте экрана. Счёт — по id (Account не сохраняется).
    val key = debt.ref.toString()
    val initialAccount = remember(key) { state.defaultAccountFor(debt) }
    var accountId by rememberSaveable(key) { mutableStateOf(initialAccount?.id) }
    val account = state.accounts.firstOrNull { it.id == accountId }
    var amountText by rememberSaveable(key) { mutableStateOf(initialAccount?.let { state.defaultAmountText(debt, it) }.orEmpty()) }
    var dateTime by rememberSaveable(key) { mutableStateOf(viewModel.now()) }
    var invalid by rememberSaveable(key) { mutableStateOf(false) }
    val partialLeft: Money? = account?.takeIf { it.currency == debt.amount.currency }?.let { acc ->
        val entered = parseShareAmount(amountText, acc.currency)?.takeIf { it.minor > 0 } ?: return@let null
        if (entered.minor < debt.remainingAmount.minor) debt.remainingAmount - entered else null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (debt.ref.direction == DebtDirection.OWED_TO_ME) R.string.debt_settle_in_title else R.string.debt_settle_out_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AccountChips(state.accounts, account?.id) { a ->
                    // Сменили счёт — подставляем остаток в его валюте.
                    if (a.currency != account?.currency) amountText = state.defaultAmountText(debt, a)
                    accountId = a.id
                }
                OutlinedTextField(
                    value = amountText,
                    onValueChange = {
                        amountText = it
                        invalid = false
                    },
                    label = { Text(stringResource(R.string.debt_settle_amount)) },
                    suffix = { Text(account?.currency?.name.orEmpty()) },
                    supportingText = partialLeft?.let { left ->
                        { Text(stringResource(R.string.debt_settled_partial_hint, formatMoney(left, locale))) }
                    },
                    isError = invalid,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                DateTimeRow(dateTime, onDate = { dateTime = dateTime.with(it) }, onTime = { dateTime = dateTime.with(it) })
            }
        },
        confirmButton = {
            TextButton(enabled = account != null, onClick = {
                val a = account ?: return@TextButton
                if (viewModel.settle(debt.ref, a, amountText, dateTime)) onDismiss() else invalid = true
            }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Отмена одного или всех погашений долга. */
@Composable
private fun UnsettleDialog(debt: Debt, viewModel: PersonDebtsViewModel, onDismiss: () -> Unit) {
    val locale = currentLocale()
    if (debt.settlements.size == 1) {
        // Отмена погашения убирает движение денег по счёту — остаток изменится, поэтому переспрашиваем.
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.debt_unsettle_title)) },
            text = { Text(stringResource(R.string.debt_unsettle_text)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.unsettle(debt.ref)
                    onDismiss()
                }) { Text(stringResource(R.string.debt_unsettle_confirm)) }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
        )
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.debt_unsettle_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.debt_unsettle_choose), style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider()
                    debt.settlements.sortedByDescending { it.occurredAt }.forEach { s ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${formatDate(s.localDate, locale)} · ${formatMoney(s.amount, locale)}",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = {
                                viewModel.deleteSettlement(s.id)
                                onDismiss()
                            }) { Text(stringResource(R.string.debt_unsettle)) }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.unsettle(debt.ref)
                    onDismiss()
                }) { Text(stringResource(R.string.debt_unsettle_all)) }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}
