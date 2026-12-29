package com.pranshulgg.clockmaster.features.tracker.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.pranshulgg.clockmaster.features.tracker.TrackerViewModel

@Composable
fun PermissionsScreen(
    navController: NavController,
    viewModel: TrackerViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val perms = state.permissions

    val runtimeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshHardware()
    }

    val adminLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshHardware()
    }

    val items: List<Triple<String, Boolean, () -> Unit>> = listOf(
        Triple("Usage Access (App & Browser stats)", perms.usageAccess) {
            viewModel.permissionManager.openUsageAccessSettings(); Unit
        },
        Triple("Notifications (Alerts & Sync service)", perms.notifications) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                runtimeLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            } else {
                viewModel.permissionManager.openNotificationSettings()
            }
            Unit
        },
        Triple("Battery Unrestricted (${state.oemGuidance.oemName})", perms.batteryOptimizationExempt) {
            viewModel.permissionManager.openBatteryOptimizationSettings(); Unit
        },
        Triple("Browser URL History (Accessibility)", perms.browserAccessibility) {
            viewModel.permissionManager.openAccessibilitySettings()
        },
        Triple("Short-Form Wellbeing (Shorts & Reels)", perms.shortFormAccessibility) {
            viewModel.permissionManager.openAccessibilitySettings()
        },
        Triple("Notification Listener", perms.notificationListener) {
            viewModel.permissionManager.openNotificationListenerSettings(); Unit
        },
        Triple("Activity Recognition (Steps)", perms.activityRecognition) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runtimeLauncher.launch(arrayOf(Manifest.permission.ACTIVITY_RECOGNITION))
            }
            Unit
        },
        Triple("Location (Diagnostics)", perms.location) {
            runtimeLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
            Unit
        },
        Triple("Phone, Contacts, Call Log & SMS", perms.phoneState && perms.contacts && perms.callLog && perms.sms) {
            runtimeLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_PHONE_STATE,
                    Manifest.permission.READ_CONTACTS,
                    Manifest.permission.READ_CALL_LOG,
                    Manifest.permission.READ_SMS
                )
            )
            Unit
        },
        Triple("Device Admin Guard", perms.deviceAdminActive) {
            adminLauncher.launch(viewModel.permissionManager.buildDeviceAdminIntent())
            Unit
        }
    )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            TrackerTopBar(
                title = "Permissions",
                subtitle = "${perms.grantedCount} of ${perms.totalCount} capabilities ready",
                onBack = { navController.popBackStack() },
                actions = {
                    IconButton(onClick = { viewModel.refreshHardware() }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh")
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
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Setup Progress: ${(perms.grantedCount * 100) / perms.totalCount}%",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { perms.grantedCount.toFloat() / perms.totalCount.toFloat() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(999.dp))
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "${state.oemGuidance.oemName}: ${state.oemGuidance.steps.joinToString(" ")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            items(items) { (label, granted, onGrant) ->
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    )
                ) {
                    ListItem(
                        leadingContent = {
                            Icon(
                                imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                                contentDescription = null,
                                tint = if (granted) Color(0xFF16A34A) else Color(0xFFD97706)
                            )
                        },
                        headlineContent = { Text(label) },
                        supportingContent = { Text(if (granted) "Granted" else "Tap Grant to configure") },
                        trailingContent = {
                            if (!granted) {
                                TextButton(onClick = onGrant) { Text("Grant") }
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun PrivacyScreen(
    navController: NavController,
    viewModel: TrackerViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val retentionOptions = listOf(30, 90, 180, 365)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            TrackerTopBar(
                title = "Privacy & Data",
                subtitle = "Consent, retention & local backups",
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
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    )
                ) {
                    Column {
                        ListItem(
                            headlineContent = { Text("Consented Monitoring") },
                            supportingContent = { Text("Pause or resume local usage & diagnostics collection") },
                            trailingContent = {
                                Switch(
                                    checked = state.settings.monitoringEnabled,
                                    onCheckedChange = { viewModel.setMonitoringEnabled(it) }
                                )
                            }
                        )
                        HorizontalDivider()
                        ListItem(
                            headlineContent = { Text("Background Sync Service") },
                            supportingContent = { Text("Transparent ongoing notification for periodic sync") },
                            trailingContent = {
                                Switch(
                                    checked = state.syncServiceRunning,
                                    onCheckedChange = { viewModel.toggleBackgroundSyncService(it) }
                                )
                            }
                        )
                        HorizontalDivider()
                        ListItem(
                            headlineContent = { Text("Wi-Fi Only Sync") },
                            trailingContent = {
                                Switch(
                                    checked = state.settings.wifiOnlySync,
                                    onCheckedChange = { viewModel.setWifiOnlySync(it) }
                                )
                            }
                        )
                        HorizontalDivider()
                        ListItem(
                            headlineContent = { Text("Auto Backup Snapshots") },
                            trailingContent = {
                                Switch(
                                    checked = state.settings.autoBackup,
                                    onCheckedChange = { viewModel.setAutoBackup(it) }
                                )
                            }
                        )
                    }
                }
            }

            item {
                TrackerSectionHeader(title = "Data Retention Window")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    retentionOptions.forEach { days ->
                        FilterChip(
                            selected = state.settings.retentionDays == days,
                            onClick = { viewModel.setRetentionDays(days) },
                            label = { Text("${days}d") }
                        )
                    }
                }
            }

            item {
                TrackerSectionHeader(
                    title = "Backup Snapshots (${state.backupSnapshots.size})",
                    actionLabel = "Create Backup",
                    onAction = { viewModel.createBackupSnapshot() }
                )
                if (state.backupSnapshots.isEmpty()) {
                    TrackerEmptyState(
                        icon = Icons.Rounded.Backup,
                        title = "No backup snapshots yet",
                        subtitle = "Tap Create Backup to store a verified local snapshot with SHA-256 checksum."
                    )
                } else {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                        )
                    ) {
                        Column {
                            state.backupSnapshots.forEachIndexed { idx, b ->
                                if (idx > 0) HorizontalDivider()
                                ListItem(
                                    headlineContent = { Text(b.label) },
                                    supportingContent = {
                                        Text("${b.recordCount} records · ${b.sizeBytes} B · ${b.checksum}")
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

@Composable
fun DeletionProtectionScreen(
    navController: NavController,
    viewModel: TrackerViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val adminLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshHardware()
    }

    val installedCount = state.installedApps.count { it.status == "installed" }
    val missingCount = state.installedApps.count { it.status == "missing" }
    val reinstalledCount = state.installedApps.count { it.status == "reinstalled" }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            TrackerTopBar(
                title = "Protection & Inventory",
                subtitle = "Device Admin & app inventory audit",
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
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Security,
                                contentDescription = null,
                                tint = if (state.permissions.deviceAdminActive) Color(0xFF16A34A) else Color(0xFFD97706)
                            )
                            Spacer(Modifier.padding(6.dp))
                            Text(
                                text = if (state.permissions.deviceAdminActive) {
                                    "Device Admin Guard Active"
                                } else {
                                    "Device Admin Guard Inactive"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Protects Clock Master against accidental uninstallation. You can disable it anytime here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        if (state.permissions.deviceAdminActive) {
                            OutlinedButton(onClick = {
                                viewModel.permissionManager.deactivateDeviceAdmin()
                                viewModel.refreshHardware()
                            }) {
                                Text("Disable Device Admin")
                            }
                        } else {
                            Button(onClick = {
                                adminLauncher.launch(viewModel.permissionManager.buildDeviceAdminIntent())
                            }) {
                                Text("Enable Device Admin")
                            }
                        }
                    }
                }
            }

            item {
                TrackerSectionHeader(title = "Installed App Inventory")
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    )
                ) {
                    ListItem(
                        headlineContent = { Text("$installedCount installed · $missingCount missing · $reinstalledCount reinstalled") },
                        supportingContent = { Text("Automatically compared on every diagnostics sync") }
                    )
                }
            }

            item { TrackerSectionHeader(title = "Soft-Delete & Removal Events") }
            if (state.deletionEvents.isEmpty()) {
                item {
                    TrackerEmptyState(
                        icon = Icons.Rounded.Security,
                        title = "No removal events recorded",
                        subtitle = "App uninstalls or soft-deleted items appear here for recovery."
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
                                Text(if (event.restored) "Restored" else "Removed ${formatRelativeTime(event.deletedAtEpochMs)}")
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

@Composable
fun TrackerSettingsScreen(
    navController: NavController,
    viewModel: TrackerViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val phone = state.phoneDataSummary

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            TrackerTopBar(
                title = "Tracker Settings",
                subtitle = "Permissions, backup & protection",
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
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    )
                ) {
                    Column {
                        ListItem(
                            leadingContent = { Icon(Icons.Rounded.AdminPanelSettings, null) },
                            headlineContent = { Text("Permissions") },
                            supportingContent = {
                                Text("${state.permissions.grantedCount}/${state.permissions.totalCount} granted")
                            },
                            modifier = Modifier.clip(RoundedCornerShape(16.dp)),
                            trailingContent = {
                                TextButton(onClick = { navController.navigate(TrackerRoutes.PERMISSIONS) }) {
                                    Text("Open")
                                }
                            }
                        )
                        HorizontalDivider()
                        ListItem(
                            leadingContent = { Icon(Icons.Rounded.PrivacyTip, null) },
                            headlineContent = { Text("Privacy, Retention & Backups") },
                            supportingContent = { Text("Retention: ${state.settings.retentionDays} days · ${state.backupSnapshots.size} backups") },
                            trailingContent = {
                                TextButton(onClick = { navController.navigate(TrackerRoutes.PRIVACY) }) {
                                    Text("Open")
                                }
                            }
                        )
                        HorizontalDivider()
                        ListItem(
                            leadingContent = { Icon(Icons.Rounded.Security, null) },
                            headlineContent = { Text("Protection & App Inventory") },
                            supportingContent = {
                                Text(if (state.permissions.deviceAdminActive) "Device Admin active" else "Device Admin inactive")
                            },
                            trailingContent = {
                                TextButton(onClick = { navController.navigate(TrackerRoutes.PROTECTION) }) {
                                    Text("Open")
                                }
                            }
                        )
                    }
                }
            }

            item {
                TrackerSectionHeader(title = "Device & Phone Diagnostics Summary")
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    )
                ) {
                    Column {
                        ListItem(
                            headlineContent = { Text("SIM / Contacts / Call Log / SMS") },
                            supportingContent = {
                                Text(
                                    "SIMs: ${phone["simCount"] ?: 0} · Contacts: ${phone["contactsCount"] ?: 0} · Calls: ${phone["callLogsCount"] ?: 0} · SMS: ${phone["smsCount"] ?: 0}"
                                )
                            }
                        )
                        HorizontalDivider()
                        ListItem(
                            headlineContent = { Text("Battery & Notifications") },
                            supportingContent = {
                                Text(
                                    "Battery: ${state.batteryInfo["level"] ?: "--"}% · Queued notifications: ${state.notifications.size}"
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}
