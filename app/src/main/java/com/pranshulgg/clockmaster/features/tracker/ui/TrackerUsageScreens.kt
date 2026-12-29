package com.pranshulgg.clockmaster.features.tracker.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.pranshulgg.clockmaster.features.tracker.TrackerViewModel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AppUsageScreen(
    navController: NavController,
    viewModel: TrackerViewModel
) {
    val state by viewModel.uiState.collectAsState()
    var query by remember { mutableStateOf("") }
    var browsersOnly by remember { mutableStateOf(false) }

    val todayKey = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val filtered = remember(state.usageSummaries, query, browsersOnly, todayKey) {
        state.usageSummaries
            .filter { it.dateKey == todayKey }
            .filter { !browsersOnly || it.isBrowser }
            .filter {
                query.isBlank() ||
                    it.displayName.contains(query, ignoreCase = true) ||
                    it.packageName.contains(query, ignoreCase = true)
            }
            .sortedByDescending { it.totalUsageSeconds }
    }
    val totalSec = filtered.sumOf { it.totalUsageSeconds }
    val maxSec = filtered.firstOrNull()?.totalUsageSeconds ?: 1

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            TrackerTopBar(
                title = "App Usage",
                subtitle = "Today · ${formatDurationSeconds(totalSec)} across ${filtered.size} apps",
                onBack = { navController.popBackStack() }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Search apps or package names...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp)
                )
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !browsersOnly,
                        onClick = { browsersOnly = false },
                        label = { Text("All apps") }
                    )
                    FilterChip(
                        selected = browsersOnly,
                        onClick = { browsersOnly = true },
                        label = { Text("Browsers only") }
                    )
                }
            }
            if (filtered.isEmpty()) {
                item {
                    TrackerEmptyState(
                        icon = Icons.Rounded.Apps,
                        title = "No matching usage records",
                        subtitle = "Grant Usage Access and tap Sync on Dashboard to load real app usage."
                    )
                }
            } else {
                item {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                        )
                    ) {
                        Column {
                            filtered.forEachIndexed { idx, app ->
                                if (idx > 0) HorizontalDivider()
                                TrackerUsageBarRow(
                                    appName = app.displayName,
                                    packageName = app.packageName,
                                    durationSeconds = app.totalUsageSeconds,
                                    maxDurationSeconds = maxSec,
                                    sessionCount = app.sessionCount,
                                    isBrowser = app.isBrowser
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BrowserUsageScreen(
    navController: NavController,
    viewModel: TrackerViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val todayKey = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val browserApps = remember(state.usageSummaries, todayKey) {
        state.usageSummaries
            .filter { it.dateKey == todayKey && it.isBrowser }
            .sortedByDescending { it.totalUsageSeconds }
    }
    val maxSec = browserApps.firstOrNull()?.totalUsageSeconds ?: 1

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            TrackerTopBar(
                title = "Browser Usage",
                subtitle = "${browserApps.size} browsers · ${state.browserVisits.size} URL visits",
                onBack = { navController.popBackStack() }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { TrackerSectionHeader(title = "Browser App Durations") }
            if (browserApps.isEmpty()) {
                item {
                    TrackerEmptyState(
                        icon = Icons.Rounded.Public,
                        title = "No browser usage recorded today",
                        subtitle = "Browser durations appear here after Usage Access is granted."
                    )
                }
            } else {
                item {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                        )
                    ) {
                        Column {
                            browserApps.forEachIndexed { idx, app ->
                                if (idx > 0) HorizontalDivider()
                                TrackerUsageBarRow(
                                    appName = app.displayName,
                                    packageName = app.packageName,
                                    durationSeconds = app.totalUsageSeconds,
                                    maxDurationSeconds = maxSec,
                                    sessionCount = app.sessionCount,
                                    isBrowser = true
                                )
                            }
                        }
                    }
                }
            }

            item { TrackerSectionHeader(title = "Visited URLs (Accessibility)") }
            if (state.browserVisits.isEmpty()) {
                item {
                    TrackerEmptyState(
                        icon = Icons.Rounded.Public,
                        title = "No URL history captured",
                        subtitle = if (state.permissions.browserAccessibility) {
                            "URLs visited in supported browsers will appear here."
                        } else {
                            "Enable Clock Master URL History in Accessibility Settings to log visited URLs."
                        }
                    )
                }
            } else {
                items(state.browserVisits, key = { it.id }) { visit ->
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                        )
                    ) {
                        ListItem(
                            headlineContent = {
                                Text(
                                    text = visit.domain.ifBlank { visit.url },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            supportingContent = {
                                Text(
                                    text = "${visit.browserName} · ${visit.url}",
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            trailingContent = {
                                Text(
                                    text = formatRelativeTime(visit.visitedAtEpochMs),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ActivityHistoryScreen(
    navController: NavController,
    viewModel: TrackerViewModel
) {
    val state by viewModel.uiState.collectAsState()
    var tab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Sessions", "Audit Logs", "Deletions")

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            TrackerTopBar(
                title = "Activity History",
                subtitle = "${state.recentSessions.size} sessions · ${state.auditLogs.size} events",
                onBack = { navController.popBackStack() }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                tabs.forEachIndexed { idx, label ->
                    SegmentedButton(
                        selected = tab == idx,
                        onClick = { tab = idx },
                        shape = SegmentedButtonDefaults.itemShape(idx, tabs.size)
                    ) {
                        Text(label)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                when (tab) {
                    0 -> {
                        if (state.recentSessions.isEmpty()) {
                            item {
                                TrackerEmptyState(
                                    icon = Icons.Rounded.History,
                                    title = "No usage sessions yet",
                                    subtitle = "Sessions are recorded when Usage Access is granted."
                                )
                            }
                        } else {
                            items(state.recentSessions, key = { it.id }) { session ->
                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                                    )
                                ) {
                                    ListItem(
                                        headlineContent = { Text(session.displayName) },
                                        supportingContent = { Text("${session.dateKey} · ${session.packageName}") },
                                        trailingContent = {
                                            Text(
                                                text = formatDurationSeconds(session.durationSeconds),
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                    1 -> {
                        if (state.auditLogs.isEmpty()) {
                            item {
                                TrackerEmptyState(
                                    icon = Icons.Rounded.History,
                                    title = "No audit logs yet",
                                    subtitle = "Sync, privacy, and inventory events appear here."
                                )
                            }
                        } else {
                            items(state.auditLogs, key = { it.id }) { log ->
                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                                    )
                                ) {
                                    ListItem(
                                        headlineContent = { Text(log.title) },
                                        supportingContent = { Text(log.detail) },
                                        trailingContent = {
                                            Text(
                                                text = formatRelativeTime(log.createdAtEpochMs),
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                    else -> {
                        if (state.deletionEvents.isEmpty()) {
                            item {
                                TrackerEmptyState(
                                    icon = Icons.Rounded.DeleteOutline,
                                    title = "No deletion events",
                                    subtitle = "Uninstalled apps or soft-deleted records appear here."
                                )
                            }
                        } else {
                            items(state.deletionEvents, key = { it.id }) { event ->
                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                                    )
                                ) {
                                    ListItem(
                                        headlineContent = { Text(event.label) },
                                        supportingContent = {
                                            Text(if (event.restored) "Restored" else "Removed · ${formatRelativeTime(event.deletedAtEpochMs)}")
                                        },
                                        trailingContent = {
                                            if (!event.restored) {
                                                TextButton(onClick = { viewModel.restoreDeletionEvent(event.id) }) {
                                                    Text("Restore")
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ReportsScreen(
    navController: NavController,
    viewModel: TrackerViewModel
) {
    val state by viewModel.uiState.collectAsState()
    var selectedDays by remember { mutableIntStateOf(7) }
    var exportPreview by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val periodSummaries = remember(state.usageSummaries, selectedDays) {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cutoff = fmt.format(Date(System.currentTimeMillis() - (selectedDays - 1) * 86_400_000L))
        state.usageSummaries.filter { it.dateKey >= cutoff }
    }

    val aggregated = remember(periodSummaries) {
        periodSummaries.groupBy { it.packageName }.map { (pkg, list) ->
            val first = list.first()
            first.copy(
                totalUsageSeconds = list.sumOf { it.totalUsageSeconds },
                sessionCount = list.sumOf { it.sessionCount }
            )
        }.sortedByDescending { it.totalUsageSeconds }
    }

    val totalSec = aggregated.sumOf { it.totalUsageSeconds }
    val browserSec = aggregated.filter { it.isBrowser }.sumOf { it.totalUsageSeconds }
    val avgPerDay = if (selectedDays > 0) totalSec / selectedDays else totalSec
    val maxSec = aggregated.firstOrNull()?.totalUsageSeconds ?: 1

    if (exportPreview != null) {
        AlertDialog(
            onDismissRequest = { exportPreview = null },
            title = { Text("Usage Export Preview") },
            text = {
                Text(
                    text = exportPreview!!.take(600),
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                TextButton(onClick = { exportPreview = null }) {
                    Text("Close")
                }
            }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            TrackerTopBar(
                title = "Reports",
                subtitle = "Daily · Weekly · Monthly Analytics",
                onBack = { navController.popBackStack() },
                actions = {
                    IconButton(onClick = {
                        scope.launch {
                            exportPreview = viewModel.buildExportJson(selectedDays)
                        }
                    }) {
                        Icon(Icons.Rounded.Download, contentDescription = "Preview JSON export")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                val options = listOf(1 to "Daily", 7 to "Weekly", 30 to "Monthly")
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    options.forEachIndexed { idx, (days, label) ->
                        SegmentedButton(
                            selected = selectedDays == days,
                            onClick = { selectedDays = days },
                            shape = SegmentedButtonDefaults.itemShape(idx, options.size)
                        ) {
                            Text(label)
                        }
                    }
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TrackerKpiCard(
                        label = "Total Usage",
                        value = formatDurationSeconds(totalSec),
                        subtitle = "Avg ${formatDurationSeconds(avgPerDay)}/day",
                        icon = Icons.Rounded.Timer,
                        accentColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    TrackerKpiCard(
                        label = "Browser Share",
                        value = if (totalSec > 0) "${((browserSec * 100f) / totalSec).toInt()}%" else "0%",
                        subtitle = formatDurationSeconds(browserSec),
                        icon = Icons.Rounded.Public,
                        accentColor = Color(0xFF6366F1),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            item {
                TrackerSectionHeader(title = "Top Apps in Period")
                if (aggregated.isEmpty()) {
                    TrackerEmptyState(
                        icon = Icons.Rounded.Assessment,
                        title = "No usage data in selected period",
                        subtitle = "Sync usage stats to generate reports."
                    )
                } else {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                        )
                    ) {
                        Column {
                            aggregated.take(20).forEachIndexed { idx, app ->
                                if (idx > 0) HorizontalDivider()
                                TrackerUsageBarRow(
                                    appName = app.displayName,
                                    packageName = app.packageName,
                                    durationSeconds = app.totalUsageSeconds,
                                    maxDurationSeconds = maxSec,
                                    sessionCount = app.sessionCount,
                                    isBrowser = app.isBrowser
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
