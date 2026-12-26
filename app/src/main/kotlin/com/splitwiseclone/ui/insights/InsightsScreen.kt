package com.splitwiseclone.ui.insights

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.splitwiseclone.AppContainer
import com.splitwiseclone.bridge.ExportFileResponse
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.ui.components.BarDatum
import com.splitwiseclone.ui.components.ChartSlice
import com.splitwiseclone.ui.components.CurrencyChip
import com.splitwiseclone.ui.components.DatePickerField
import com.splitwiseclone.ui.components.DonutChart
import com.splitwiseclone.ui.components.EmptyStateView
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.GroupedBarChart
import com.splitwiseclone.ui.components.GroupedBarDatum
import com.splitwiseclone.ui.components.HorizontalBarChart
import com.splitwiseclone.ui.components.LineChart
import com.splitwiseclone.ui.components.LineDatum
import com.splitwiseclone.ui.components.LoadingOverlay
import com.splitwiseclone.ui.components.SectionHeader
import com.splitwiseclone.ui.components.categoryLabel
import com.splitwiseclone.ui.theme.SplitwiseTheme
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InsightsScreen(
    container: AppContainer,
    initialGroupId: String? = null,
    onNavigateBack: () -> Unit,
    refreshVersion: Int = 0,
    modifier: Modifier = Modifier,
) {
    val viewModel: InsightsViewModel = viewModel(
        factory = InsightsViewModel.factory(container.engine),
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var exportMenuExpanded by remember { mutableStateOf(false) }
    var groupMenuExpanded by remember { mutableStateOf(false) }
    var showCustomDates by remember { mutableStateOf(false) }
    var csvWaitingForSaf by remember { mutableStateOf<ExportFileResponse?>(null) }

    val saveCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        val payload = csvWaitingForSaf
        csvWaitingForSaf = null
        if (uri != null && payload != null) {
            scope.launch {
                container.exportShareHelper.writeTextToUri(uri, payload.content).fold(
                    onSuccess = { viewModel.notifyMessage("Saved ${payload.filename}") },
                    onFailure = { err ->
                        viewModel.notifyMessage(err.message ?: "Failed to save CSV.", isError = true)
                    },
                )
            }
        }
    }

    LaunchedEffect(initialGroupId) {
        viewModel.initialize(initialGroupId)
    }

    LaunchedEffect(refreshVersion) {
        if (refreshVersion > 0) {
            viewModel.refresh()
        }
    }

    LaunchedEffect(state.infoMessage) {
        val message = state.infoMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearInfo()
    }

    LaunchedEffect(state.pendingCsvExport, state.pendingCsvAction) {
        val exportFile = state.pendingCsvExport ?: return@LaunchedEffect
        val action = state.pendingCsvAction ?: return@LaunchedEffect
        viewModel.consumePendingCsv()
        when (action) {
            CsvExportAction.SHARE -> {
                container.exportShareHelper.shareCsv(exportFile.filename, exportFile.content)
                    .onFailure { err ->
                        viewModel.notifyMessage(err.message ?: "Unable to share CSV.", isError = true)
                    }
            }
            CsvExportAction.SAVE_SAF -> {
                csvWaitingForSaf = exportFile
                saveCsvLauncher.launch(exportFile.filename)
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Insights & charts") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Navigate back",
                        )
                    }
                },
                actions = {
                    Box {
                        IconButton(
                            onClick = { exportMenuExpanded = true },
                            enabled = !state.isExporting,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = "Export CSV",
                            )
                        }
                        DropdownMenu(
                            expanded = exportMenuExpanded,
                            onDismissRequest = { exportMenuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("Share CSV") },
                                leadingIcon = {
                                    Icon(Icons.Default.Share, contentDescription = null)
                                },
                                onClick = {
                                    exportMenuExpanded = false
                                    viewModel.exportCsv(CsvExportAction.SHARE)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Save CSV to device…") },
                                leadingIcon = {
                                    Icon(Icons.Default.Download, contentDescription = null)
                                },
                                onClick = {
                                    exportMenuExpanded = false
                                    viewModel.exportCsv(CsvExportAction.SAVE_SAF)
                                },
                            )
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            val extended = SplitwiseTheme.colors
            val insights = state.insights
            val currency = insights?.currency ?: state.selectedCurrency
            val moneyFormatter: (Long) -> String = remember(currency) {
                { amount -> MoneyFormatter.format(amount, currency) }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Filter bar
                item(key = "filters") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item(key = "group_chip") {
                                Box {
                                    FilterChip(
                                        selected = state.selectedGroupId != null,
                                        onClick = { groupMenuExpanded = true },
                                        label = { Text(state.groupLabel()) },
                                    )
                                    DropdownMenu(
                                        expanded = groupMenuExpanded,
                                        onDismissRequest = { groupMenuExpanded = false },
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("All groups") },
                                            onClick = {
                                                groupMenuExpanded = false
                                                viewModel.selectGroup(null)
                                            },
                                        )
                                        state.groups.forEach { summary ->
                                            DropdownMenuItem(
                                                text = { Text(summary.group.name) },
                                                onClick = {
                                                    groupMenuExpanded = false
                                                    viewModel.selectGroup(summary.group.id)
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                            items(InsightsDatePreset.entries) { preset ->
                                FilterChip(
                                    selected = state.selectedPreset == preset && !showCustomDates,
                                    onClick = {
                                        showCustomDates = false
                                        viewModel.applyPreset(preset)
                                    },
                                    label = { Text(preset.label) },
                                )
                            }
                            item(key = "custom_dates_toggle") {
                                FilterChip(
                                    selected = showCustomDates,
                                    onClick = { showCustomDates = !showCustomDates },
                                    label = { Text("Custom") },
                                )
                            }
                        }

                        if (showCustomDates) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                DatePickerField(
                                    dateIso = state.startDate.orEmpty(),
                                    onDateSelected = { viewModel.updateCustomDateRange(it, state.endDate) },
                                    label = "From",
                                    modifier = Modifier.weight(1f),
                                )
                                DatePickerField(
                                    dateIso = state.endDate.orEmpty(),
                                    onDateSelected = { viewModel.updateCustomDateRange(state.startDate, it) },
                                    label = "To",
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        val currencyCodes = remember(state.currencies) {
                            if (state.currencies.isNotEmpty()) state.currencies.map { it.code }
                            else MoneyFormatter.commonCurrencies
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(currencyCodes, key = { it }) { code ->
                                CurrencyChip(
                                    currencyCode = code,
                                    selected = state.selectedCurrency.equals(code, ignoreCase = true),
                                    onClick = { viewModel.selectCurrency(code) },
                                )
                            }
                        }
                    }
                }

                if (!state.errorMessage.isNullOrBlank()) {
                    item(key = "error") {
                        ErrorBanner(
                            message = state.errorMessage.orEmpty(),
                            onRetry = viewModel::refresh,
                            onDismiss = viewModel::clearError,
                        )
                    }
                }

                if (insights == null || insights.expenseCount == 0) {
                    if (!state.isLoading) {
                        item(key = "empty") {
                            EmptyStateView(
                                icon = Icons.Default.BarChart,
                                title = "No spending data yet",
                                subtitle = "Add expenses or adjust the group/date filters to see charts.",
                            )
                        }
                    }
                } else {
                    // Summary KPIs
                    item(key = "kpis") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                KpiCard(
                                    label = "Total spent",
                                    value = moneyFormatter(insights.totalSpentMinor),
                                    modifier = Modifier.weight(1f),
                                )
                                KpiCard(
                                    label = "Your share",
                                    value = moneyFormatter(insights.yourTotalShareMinor),
                                    valueColor = extended.oweColor,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                KpiCard(
                                    label = "You paid",
                                    value = moneyFormatter(insights.yourTotalPaidMinor),
                                    valueColor = extended.owedColor,
                                    modifier = Modifier.weight(1f),
                                )
                                KpiCard(
                                    label = "Expenses",
                                    value = insights.expenseCount.toString(),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }

                    // 1. Monthly Spending Trend
                    item(key = "monthly_trend") {
                        ChartCard(title = "Monthly spending trend") {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(bottom = 8.dp),
                            ) {
                                FilterChip(
                                    selected = !state.trendShowsTotal,
                                    onClick = { viewModel.toggleTrendSeries(false) },
                                    label = { Text("Your share") },
                                )
                                FilterChip(
                                    selected = state.trendShowsTotal,
                                    onClick = { viewModel.toggleTrendSeries(true) },
                                    label = { Text("Total spent") },
                                )
                            }
                            LineChart(
                                points = insights.monthlyTrend.map { pt ->
                                    LineDatum(
                                        label = pt.month,
                                        value = if (state.trendShowsTotal) pt.totalSpentMinor else pt.yourShareMinor,
                                    )
                                },
                                lineColor = if (state.trendShowsTotal) extended.brandTeal else extended.owedColor,
                                formatValue = moneyFormatter,
                            )
                        }
                    }

                    // 2. Category Breakdown Donut + Bars
                    item(key = "category_breakdown") {
                        ChartCard(title = "Category breakdown") {
                            val palette = extended.chartPalette
                            val slices = insights.categoryBreakdown.mapIndexed { idx, item ->
                                ChartSlice(
                                    label = categoryLabel(item.category),
                                    value = item.totalMinor,
                                    color = palette[idx % palette.size],
                                )
                            }
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.Center,
                            ) {
                                DonutChart(
                                    slices = slices,
                                    centerLabel = "Total",
                                    centerValue = moneyFormatter(insights.totalSpentMinor),
                                )
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            insights.categoryBreakdown.forEachIndexed { idx, item ->
                                val color = palette[idx % palette.size]
                                val pct = String.format(Locale.US, "%.1f%%", item.percentageBp / 100.0)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(color),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "${categoryLabel(item.category)} (${item.expenseCount})",
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "$pct · ${moneyFormatter(item.totalMinor)}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            HorizontalBarChart(
                                bars = insights.categoryBreakdown.take(8).mapIndexed { idx, item ->
                                    BarDatum(
                                        label = categoryLabel(item.category),
                                        value = item.totalMinor,
                                        color = palette[idx % palette.size],
                                    )
                                },
                                formatValue = moneyFormatter,
                            )
                        }
                    }

                    // 3. Paid vs Share Comparison
                    if (insights.memberTotals.isNotEmpty()) {
                        item(key = "paid_vs_share") {
                            ChartCard(title = "Paid vs. share by member") {
                                GroupedBarChart(
                                    groups = insights.memberTotals.take(6).map { member ->
                                        GroupedBarDatum(
                                            label = member.name.split(" ").first(),
                                            firstValue = member.paidMinor,
                                            secondValue = member.owedMinor,
                                        )
                                    },
                                    firstLabel = "Paid",
                                    secondLabel = "Share",
                                    firstColor = extended.owedColor,
                                    secondColor = extended.oweColor,
                                    formatValue = moneyFormatter,
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                insights.memberTotals.forEach { member ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 3.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = member.name,
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "Paid ${moneyFormatter(member.paidMinor)} · Share ${moneyFormatter(member.owedMinor)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 4. Group Totals
                    if (insights.groupTotals.isNotEmpty()) {
                        item(key = "group_totals") {
                            ChartCard(title = "Group totals") {
                                val palette = extended.chartPalette
                                HorizontalBarChart(
                                    bars = insights.groupTotals.mapIndexed { idx, group ->
                                        BarDatum(
                                            label = "${group.name} (${group.expenseCount})",
                                            value = group.totalMinor,
                                            color = palette[idx % palette.size],
                                        )
                                    },
                                    formatValue = moneyFormatter,
                                )
                            }
                        }
                    }
                }

                // Export actions footer
                item(key = "export_actions") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionHeader(title = "Export ledger")
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = { viewModel.exportCsv(CsvExportAction.SHARE) },
                                enabled = !state.isExporting,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Share,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Share CSV")
                            }
                            OutlinedButton(
                                onClick = { viewModel.exportCsv(CsvExportAction.SAVE_SAF) },
                                enabled = !state.isExporting,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Save CSV")
                            }
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }

            if (state.isLoading || state.isExporting) {
                LoadingOverlay(
                    message = if (state.isExporting) "Generating CSV…" else "Calculating insights…",
                )
            }
        }
    }
}

@Composable
private fun KpiCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ChartCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}
