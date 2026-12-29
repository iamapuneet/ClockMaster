package com.pranshulgg.clockmaster.features.tracker.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.pranshulgg.clockmaster.features.tracker.TrackerViewModel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun TrackerDashboardScreen(
    navController: NavController,
    viewModel: TrackerViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    val todayKey = remember {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }
    val todayApps = remember(state.usageSummaries, todayKey) {
        state.usageSummaries
            .filter { it.dateKey == todayKey }
            .sortedByDescending { it.totalUsageSeconds }
    }
    val todayTotalSec = todayApps.sumOf { it.totalUsageSeconds }
    val browserTotalSec = todayApps.filter { it.isBrowser }.sumOf { it.totalUsageSeconds }
    val maxAppSec = todayApps.firstOrNull()?.totalUsageSeconds ?: 1
    val missingAppsCount = state.installedApps.count { it.status == "missing" }

    val weeklyEntries = remember(state.usageSummaries) {
        val fmtKey = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val fmtLabel = SimpleDateFormat("EEE", Locale.US)
        val cal = Calendar.getInstance()
        (6 downTo 0).map { offset ->
            cal.timeInMillis = System.currentTimeMillis() - offset * 86_400_000L
            val key = fmtKey.format(cal.time)
            val label = fmtLabel.format(cal.time).take(2)
            val total = state.usageSummaries
                .filter { it.dateKey == key }
                .sumOf { it.totalUsageSeconds }
            label to total
        }
    }

    val deviceModel = state.deviceInfo["displayModel"]?.toString()
        ?: "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TrackerTopBar(
                title = "Personal Tracker",
                subtitle = deviceModel,
                onBack = { navController.popBackStack() },
                actions = {
                    IconButton(
                        onClick = { viewModel.syncNow() },
                        enabled = !state.isBusy
                    ) {
                        if (state.isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(Icons.Rounded.Sync, contentDescription = "Sync now")
                        }
                    }
                    IconButton(onClick = { navController.navigate(TrackerRoutes.SETTINGS) }) {
                        Icon(Icons.Rounded.Settings, contentDescription = "Tracker settings")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                TrackerInfoBanner(
                    text = if (state.settings.monitoringEnabled) {
                        "Active · Consented local diagnostics. Tap to review Privacy & Data."
                    } else {
                        "Monitoring paused by owner. Tap to review Privacy & Data."
                    },
                    accentColor = if (state.settings.monitoringEnabled) Color(0xFF16A34A) else Color(0xFFD97706),
                    icon = Icons.Rounded.VerifiedUser,
                    onClick = { navController.navigate(TrackerRoutes.PRIVACY) }
                )
            }

            if (!state.permissions.usageAccess || !state.permissions.notifications) {
                item {
                    TrackerInfoBanner(
                        text = if (!state.permissions.usageAccess) {
                            "Usage Access needed — tap to grant in Android Settings for real app usage stats."
                        } else {
                            "Notifications disabled — tap to enable monitoring alerts."
                        },
                        accentColor = if (!state.permissions.usageAccess) Color(0xFFD97706) else Color(0xFF2563EB),
                        icon = if (!state.permissions.usageAccess) Icons.Rounded.AdminPanelSettings else Icons.Rounded.NotificationsOff,
                        onClick = { navController.navigate(TrackerRoutes.PERMISSIONS) }
                    )
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TrackerKpiCard(
                            label = "Today's usage",
                            value = formatDurationSeconds(todayTotalSec),
                            subtitle = if (state.permissions.usageAccess) "Actual usage stats" else "Usage Access needed",
                            icon = Icons.Rounded.Schedule,
                            accentColor = Color(0xFF7C3AED),
                            modifier = Modifier.weight(1f),
                            onClick = { navController.navigate(TrackerRoutes.APP_USAGE) }
                        )
                        TrackerKpiCard(
                            label = "Apps recorded",
                            value = todayApps.size.toString().padLeft(2, '0'),
                            subtitle = if (missingAppsCount > 0) "$missingAppsCount missing in scan" else "Today's apps",
                            icon = Icons.Rounded.Apps,
                            accentColor = Color(0xFFEA580C),
                            modifier = Modifier.weight(1f),
                            onClick = { navController.navigate(TrackerRoutes.APP_USAGE) }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TrackerKpiCard(
                            label = "Browser usage",
                            value = formatDurationSeconds(browserTotalSec),
                            subtitle = "${state.browserVisits.size} URL visits logged",
                            icon = Icons.Rounded.Public,
                            accentColor = Color(0xFF0284C7),
                            modifier = Modifier.weight(1f),
                            onClick = { navController.navigate(TrackerRoutes.BROWSER_USAGE) }
                        )
                        TrackerKpiCard(
                            label = "Sync status",
                            value = if (state.isOnline) "Online" else "Offline",
                            subtitle = formatRelativeTime(state.settings.lastSyncAtMs),
                            icon = if (state.isOnline) Icons.Rounded.CloudDone else Icons.Rounded.CloudOff,
                            accentColor = if (state.isOnline) Color(0xFF16A34A) else Color(0xFF64748B),
                            modifier = Modifier.weight(1f),
                            onClick = { navController.navigate(TrackerRoutes.PRIVACY) }
                        )
                    }
                }
            }

            item {
                TrackerSectionHeader(title = "Quick Views")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AssistChip(
                        onClick = { navController.navigate(TrackerRoutes.APP_USAGE) },
                        label = { Text("App Usage") },
                        leadingIcon = { Icon(Icons.Rounded.Apps, null, Modifier.size(18.dp)) }
                    )
                    AssistChip(
                        onClick = { navController.navigate(TrackerRoutes.BROWSER_USAGE) },
                        label = { Text("Browsers") },
                        leadingIcon = { Icon(Icons.Rounded.Public, null, Modifier.size(18.dp)) }
                    )
                    AssistChip(
                        onClick = { navController.navigate(TrackerRoutes.ACTIVITY_HISTORY) },
                        label = { Text("History") },
                        leadingIcon = { Icon(Icons.Rounded.History, null, Modifier.size(18.dp)) }
                    )
                    AssistChip(
                        onClick = { navController.navigate(TrackerRoutes.SENSORS) },
                        label = { Text("Sensors & Steps") },
                        leadingIcon = { Icon(Icons.Rounded.Sensors, null, Modifier.size(18.dp)) }
                    )
                    AssistChip(
                        onClick = { navController.navigate(TrackerRoutes.CONNECTIVITY) },
                        label = { Text("Connectivity") },
                        leadingIcon = { Icon(Icons.Rounded.WifiTethering, null, Modifier.size(18.dp)) }
                    )
                    AssistChip(
                        onClick = { navController.navigate(TrackerRoutes.SHORT_FORM) },
                        label = { Text("Shorts & Reels") },
                        leadingIcon = { Icon(Icons.Rounded.OndemandVideo, null, Modifier.size(18.dp)) }
                    )
                    AssistChip(
                        onClick = { navController.navigate(TrackerRoutes.REPORTS) },
                        label = { Text("Reports") },
                        leadingIcon = { Icon(Icons.Rounded.Assessment, null, Modifier.size(18.dp)) }
                    )
                    AssistChip(
                        onClick = { navController.navigate(TrackerRoutes.PROTECTION) },
                        label = { Text("Protection") },
                        leadingIcon = { Icon(Icons.Rounded.Shield, null, Modifier.size(18.dp)) }
                    )
                }
            }

            item {
                TrackerSectionHeader(
                    title = "7-Day Activity Trend",
                    actionLabel = "Reports",
                    onAction = { navController.navigate(TrackerRoutes.REPORTS) }
                )
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    )
                ) {
                    TrackerWeeklyBarChart(
                        dailyEntries = weeklyEntries,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }

            item {
                TrackerSectionHeader(
                    title = "Today's application usage",
                    actionLabel = "See all",
                    onAction = { navController.navigate(TrackerRoutes.APP_USAGE) }
                )
                if (todayApps.isEmpty()) {
                    TrackerEmptyState(
                        icon = Icons.Rounded.Assessment,
                        title = if (state.permissions.usageAccess) {
                            "No App Usage Recorded Yet Today"
                        } else {
                            "Usage Access Required"
                        },
                        subtitle = if (state.permissions.usageAccess) {
                            "Use apps on your phone and tap Sync to refresh today's breakdown."
                        } else {
                            "Grant Usage Access in Permissions to track real app durations."
                        }
                    )
                } else {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                        )
                    ) {
                        Column {
                            todayApps.take(6).forEachIndexed { index, app ->
                                if (index > 0) HorizontalDivider()
                                TrackerUsageBarRow(
                                    appName = app.displayName,
                                    packageName = app.packageName,
                                    durationSeconds = app.totalUsageSeconds,
                                    maxDurationSeconds = maxAppSec,
                                    sessionCount = app.sessionCount,
                                    isBrowser = app.isBrowser
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

private fun String.padLeft(length: Int, padChar: Char): String = padStart(length, padChar)
