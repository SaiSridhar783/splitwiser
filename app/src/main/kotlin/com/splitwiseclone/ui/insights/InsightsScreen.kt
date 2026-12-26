package com.splitwiseclone.ui.insights

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.splitwiseclone.AppContainer
import com.splitwiseclone.bridge.ExportFileResponse
import com.splitwiseclone.bridge.InsightsResponse
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.bridge.MonthlyTrendPoint
import com.splitwiseclone.ui.components.AppTopBar
import com.splitwiseclone.ui.components.BusyIndicator
import com.splitwiseclone.ui.components.ChipRow
import com.splitwiseclone.ui.components.ChoiceChip
import com.splitwiseclone.ui.components.ColumnChart
import com.splitwiseclone.ui.components.ColumnDatum
import com.splitwiseclone.ui.components.DatePickerField
import com.splitwiseclone.ui.components.EmptyStateView
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.IconTile
import com.splitwiseclone.ui.components.LegendItem
import com.splitwiseclone.ui.components.ListCard
import com.splitwiseclone.ui.components.Meter
import com.splitwiseclone.ui.components.PairedBars
import com.splitwiseclone.ui.components.SectionHeader
import com.splitwiseclone.ui.components.categoryIcon
import com.splitwiseclone.ui.components.categoryLabel
import com.splitwiseclone.ui.components.currencyCodes
import com.splitwiseclone.ui.components.currencyLabel
import com.splitwiseclone.ui.components.monthTitle
import com.splitwiseclone.ui.components.shortMonth
import com.splitwiseclone.ui.theme.SplitwiseTheme
import com.splitwiseclone.ui.theme.tabular
import kotlinx.coroutines.launch
import java.time.YearMonth
import kotlin.math.roundToInt

private const val MONTHS_SHOWN = 8
private const val PEOPLE_SHOWN = 6

@Composable
fun InsightsScreen(
    container: AppContainer,
    initialGroupId: String? = null,
    onNavigateBack: () -> Unit,
    refreshVersion: Int = 0,
    modifier: Modifier = Modifier,
) {
    val vm: InsightsViewModel = viewModel(factory = InsightsViewModel.factory(container.engine))
    val state by vm.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var customDates by remember { mutableStateOf(false) }
    var csvToSave by remember { mutableStateOf<ExportFileResponse?>(null) }

    val saveCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val file = csvToSave
        csvToSave = null
        if (uri != null && file != null) {
            scope.launch {
                container.exportShareHelper.writeTextToUri(uri, file.content).fold(
                    onSuccess = { vm.notifyMessage("CSV saved") },
                    onFailure = { vm.notifyMessage(it.message ?: "Could not save the CSV.", isError = true) },
                )
            }
        }
    }

    LaunchedEffect(Unit) { vm.initialize(initialGroupId) }

    LaunchedEffect(refreshVersion) {
        if (refreshVersion > 0) vm.refresh()
    }

    LaunchedEffect(state.infoMessage) {
        val message = state.infoMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        vm.clearInfo()
    }

    LaunchedEffect(state.pendingCsvExport, state.pendingCsvAction) {
        val file = state.pendingCsvExport ?: return@LaunchedEffect
        val action = state.pendingCsvAction ?: return@LaunchedEffect
        vm.consumePendingCsv()
        when (action) {
            CsvExportAction.SHARE -> container.exportShareHelper.shareCsv(file.filename, file.content)
                .onFailure { vm.notifyMessage(it.message ?: "Could not share the CSV.", isError = true) }
            CsvExportAction.SAVE_SAF -> {
                csvToSave = file
                saveCsv.launch(file.filename)
            }
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            AppTopBar(title = "Insights", onBack = onNavigateBack) {
                ExportMenu(enabled = !state.isExporting, onExport = vm::exportCsv)
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            ) {
                item(key = "filters") {
                    FilterBar(
                        state = state,
                        vm = vm,
                        customDates = customDates,
                        onCustomDates = { customDates = it },
                    )
                }
                state.errorMessage?.let { message ->
                    item(key = "error") {
                        ErrorBanner(
                            message = message,
                            onRetry = vm::refresh,
                            onDismiss = vm::clearError,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                }

                val insights = state.insights
                if (insights == null || insights.expenseCount == 0) {
                    if (!state.isLoading) {
                        item(key = "empty") {
                            EmptyStateView(
                                icon = Icons.Default.BarChart,
                                title = "Nothing spent here",
                                subtitle = "Choose a longer period or another group.",
                            )
                        }
                    }
                    return@LazyColumn
                }

                val everyone = state.trendShowsTotal
                val money = { amount: Long -> MoneyFormatter.format(amount, insights.currency) }

                item(key = "months") {
                    MonthsCard(insights, everyone, money, onMeasureChange = vm::toggleTrendSeries)
                }

                item(key = "categories_header") { SectionHeader("Where it went") }
                item(key = "categories") {
                    val rows = insights.categoryBreakdown
                        .map { it.category to if (everyone) it.totalMinor else it.yourShareMinor }
                    RankedCard(
                        rows = rows.map { (category, amount) ->
                            Ranked(categoryLabel(category), amount, categoryIcon(category))
                        },
                        money = money,
                    )
                }

                if (insights.memberTotals.size > 1) {
                    item(key = "people_header") { SectionHeader("Who paid, who used") }
                    item(key = "people") { PeopleCard(insights, money) }
                }

                if (state.selectedGroupId == null && insights.groupTotals.size > 1) {
                    item(key = "groups_header") { SectionHeader("By group") }
                    item(key = "groups") {
                        RankedCard(
                            rows = insights.groupTotals.map {
                                Ranked(
                                    label = if (it.groupId == null) "No group" else it.name,
                                    amount = if (everyone) it.totalMinor else it.yourShareMinor,
                                )
                            },
                            money = money,
                        )
                    }
                }
            }
            if (state.isLoading || state.isExporting) BusyIndicator()
        }
    }
}

@Composable
private fun ExportMenu(enabled: Boolean, onExport: (CsvExportAction) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val choose = { action: CsvExportAction ->
        open = false
        onExport(action)
    }
    Box {
        IconButton(onClick = { open = true }, enabled = enabled) {
            Icon(Icons.Default.Download, contentDescription = "Export as CSV")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Share CSV") },
                leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                onClick = { choose(CsvExportAction.SHARE) },
            )
            DropdownMenuItem(
                text = { Text("Save CSV") },
                leadingIcon = { Icon(Icons.Default.Save, contentDescription = null) },
                onClick = { choose(CsvExportAction.SAVE_SAF) },
            )
        }
    }
}

@Composable
private fun FilterBar(
    state: InsightsUiState,
    vm: InsightsViewModel,
    customDates: Boolean,
    onCustomDates: (Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ChipRow {
            MenuChip(
                label = state.groupLabel(),
                active = state.selectedGroupId != null,
                options = listOf(null to "All groups") + state.groups.map { it.group.id to it.group.name },
                onSelect = vm::selectGroup,
            )
            MenuChip(
                label = currencyLabel(state.selectedCurrency),
                active = false,
                options = currencyCodes(state.currencies, state.selectedCurrency).map { it to currencyLabel(it) },
                onSelect = { code -> code?.let(vm::selectCurrency) },
            )
            InsightsDatePreset.entries.forEach { preset ->
                ChoiceChip(
                    label = preset.label,
                    selected = !customDates && state.selectedPreset == preset,
                    onClick = {
                        onCustomDates(false)
                        vm.applyPreset(preset)
                    },
                )
            }
            ChoiceChip("Custom", customDates, onClick = { onCustomDates(!customDates) })
        }
        if (customDates) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DatePickerField(
                    dateIso = state.startDate.orEmpty(),
                    onDateSelected = { vm.updateCustomDateRange(it, state.endDate) },
                    label = "From",
                    modifier = Modifier.weight(1f),
                )
                DatePickerField(
                    dateIso = state.endDate.orEmpty(),
                    onDateSelected = { vm.updateCustomDateRange(state.startDate, it) },
                    label = "To",
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun MenuChip(
    label: String,
    active: Boolean,
    options: List<Pair<String?, String>>,
    onSelect: (String?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        ChoiceChip(
            label = label,
            selected = active,
            onClick = { open = true },
            trailing = { Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, Modifier.size(18.dp)) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (id, name) ->
                DropdownMenuItem(
                    text = { Text(name) },
                    onClick = {
                        onSelect(id)
                        open = false
                    },
                )
            }
        }
    }
}

/** Fills in months with no spending, so equal gaps on the chart always mean equal time. */
internal fun continuousMonths(points: List<MonthlyTrendPoint>, limit: Int): List<MonthlyTrendPoint> {
    val byMonth = points.mapNotNull { point ->
        runCatching { YearMonth.parse(point.month) }.getOrNull()?.let { it to point }
    }.toMap()
    val last = byMonth.keys.maxOrNull() ?: return emptyList()
    val first = maxOf(byMonth.keys.min(), last.minusMonths(limit - 1L))
    return generateSequence(first) { it.plusMonths(1) }
        .takeWhile { it <= last }
        .map { byMonth[it] ?: MonthlyTrendPoint(month = it.toString()) }
        .toList()
}

@Composable
private fun MonthsCard(
    insights: InsightsResponse,
    everyone: Boolean,
    money: (Long) -> String,
    onMeasureChange: (Boolean) -> Unit,
) {
    val months = remember(insights) { continuousMonths(insights.monthlyTrend, MONTHS_SHOWN) }
    var chosen by remember(insights) { mutableStateOf(months.lastIndex) }
    if (months.isEmpty()) return
    val value = { point: MonthlyTrendPoint -> if (everyone) point.totalSpentMinor else point.yourShareMinor }
    val month = months[chosen]
    val change = months.getOrNull(chosen - 1)?.let(value)?.takeIf { it > 0L }?.let { before ->
        ((value(month) - before) * 100.0 / before).roundToInt()
    }

    ListCard(Modifier.padding(top = 16.dp)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 20.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChip("Your share", !everyone, onClick = { onMeasureChange(false) })
                ChoiceChip("Everyone", everyone, onClick = { onMeasureChange(true) })
            }
            Spacer(Modifier.height(18.dp))
            Column(Modifier.semantics(mergeDescendants = true) {}) {
                Text(
                    text = monthTitle(month.month),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(money(value(month)), style = MaterialTheme.typography.displaySmall)
                Text(
                    text = when {
                        change == null -> "Nothing to compare with the month before"
                        change == 0 -> "Same as the month before"
                        change > 0 -> "$change% more than the month before"
                        else -> "${-change}% less than the month before"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (months.size > 1) {
                Spacer(Modifier.height(20.dp))
                ColumnChart(
                    data = months.map {
                        ColumnDatum(shortMonth(it.month), value(it), "${monthTitle(it.month)}, ${money(value(it))}")
                    },
                    selectedIndex = chosen,
                    onSelect = { chosen = it },
                )
            }
            Spacer(Modifier.height(16.dp))
            val period = if (everyone) insights.totalSpentMinor else insights.yourTotalShareMinor
            Text(
                text = "${money(period)} over the whole period, ${insights.expenseCount} expenses. " +
                    "You paid ${money(insights.yourTotalPaidMinor)} of it up front.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private data class Ranked(val label: String, val amount: Long, val icon: ImageVector? = null)

/** Largest first, one colour: length already says everything the colour could. */
@Composable
private fun RankedCard(rows: List<Ranked>, money: (Long) -> String) {
    val sorted = rows.filter { it.amount > 0L }.sortedByDescending { it.amount }
    val max = sorted.firstOrNull()?.amount ?: return
    val total = sorted.sumOf { it.amount }
    ListCard {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            sorted.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp).semantics(mergeDescendants = true) {},
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (row.icon != null) {
                        IconTile(row.icon)
                        Spacer(Modifier.width(14.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Row {
                            Text(row.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            Text(money(row.amount), style = MaterialTheme.typography.titleSmall.tabular)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Meter(
                                fraction = row.amount.toFloat() / max,
                                color = MaterialTheme.colorScheme.primary,
                                height = 6.dp,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = (row.amount * 100.0 / total).roundToInt().let { if (it == 0) "<1%" else "$it%" },
                                style = MaterialTheme.typography.labelSmall.tabular,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 10.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PeopleCard(insights: InsightsResponse, money: (Long) -> String) {
    val people = insights.memberTotals.take(PEOPLE_SHOWN)
    val max = people.maxOf { maxOf(it.paidMinor, it.owedMinor) }
    ListCard {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                LegendItem("Paid up front", MaterialTheme.colorScheme.primary)
                LegendItem("Share of the costs", SplitwiseTheme.colors.chartSecondary)
            }
            people.forEach { person ->
                PairedBars(
                    title = person.name,
                    firstValue = person.paidMinor,
                    secondValue = person.owedMinor,
                    max = max,
                    formatValue = money,
                )
            }
        }
    }
}
