package com.pranshulgg.clockmaster.features.tracker.ui

import android.app.Activity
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
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.pranshulgg.clockmaster.features.tracker.TrackerViewModel
import kotlin.math.roundToInt

@Composable
fun ShortFormScreen(
    navController: NavController,
    viewModel: TrackerViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val summary = state.shortFormSummary
    val shortsMin = ((summary["shortsDurationMs"] as? Number)?.toLong() ?: 0L) / 60_000L
    val reelsMin = ((summary["reelsDurationMs"] as? Number)?.toLong() ?: 0L) / 60_000L
    val remainingMin = (summary["remainingCombinedMinutes"] as? Number)?.toInt() ?: 0
    val scrolls = (summary["observedScrolls"] as? Number)?.toInt() ?: 0
    val transitions = (summary["contentTransitions"] as? Number)?.toInt() ?: 0
    val policy = summary["policy"] as? Map<*, *> ?: emptyMap<String, Any>()
    val blockingEnabled = (policy["blockingEnabled"] as? Boolean) ?: false
    val combinedLimit = (policy["combinedDailyLimitMinutes"] as? Number)?.toInt() ?: 90
    var sliderLimit by remember(combinedLimit) { mutableFloatStateOf(combinedLimit.toFloat()) }

    @Suppress("UNCHECKED_CAST")
    val recentSessions = summary["recentSessions"] as? List<Map<String, Any?>> ?: emptyList()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            TrackerTopBar(
                title = "Shorts & Reels",
                subtitle = "Short-form wellbeing & limits",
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
            if (!state.permissions.shortFormAccessibility) {
                item {
                    TrackerInfoBanner(
                        text = "Short-Form Accessibility is off — tap to enable detection for YouTube Shorts & Instagram Reels.",
                        accentColor = Color(0xFFD97706),
                        icon = Icons.Rounded.OndemandVideo,
                        onClick = { viewModel.permissionManager.openAccessibilitySettings() }
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TrackerKpiCard(
                        label = "YouTube Shorts",
                        value = "${shortsMin}m",
                        subtitle = "$scrolls scrolls today",
                        icon = Icons.Rounded.OndemandVideo,
                        accentColor = Color(0xFFDC2626),
                        modifier = Modifier.weight(1f)
                    )
                    TrackerKpiCard(
                        label = "Instagram Reels",
                        value = "${reelsMin}m",
                        subtitle = "$transitions transitions",
                        icon = Icons.Rounded.Timer,
                        accentColor = Color(0xFF9333EA),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Daily Combined Limit: ${sliderLimit.roundToInt()} min (Remaining: ${remainingMin}m)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Slider(
                            value = sliderLimit,
                            onValueChange = { sliderLimit = it },
                            valueRange = 15f..240f,
                            steps = 14
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Enforce blocking overlay", style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = blockingEnabled,
                                onCheckedChange = { checked ->
                                    viewModel.saveShortFormPolicy(
                                        mapOf(
                                            "combinedDailyLimitMinutes" to sliderLimit.roundToInt(),
                                            "blockingEnabled" to checked
                                        )
                                    )
                                }
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    viewModel.saveShortFormPolicy(
                                        mapOf(
                                            "combinedDailyLimitMinutes" to sliderLimit.roundToInt(),
                                            "blockingEnabled" to blockingEnabled
                                        )
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Save Limit")
                            }
                            OutlinedButton(
                                onClick = { viewModel.grantShortFormOverride(5) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("+5m Override")
                            }
                        }
                    }
                }
            }

            item { TrackerSectionHeader(title = "Recent Short-Form Sessions") }
            if (recentSessions.isEmpty()) {
                item {
                    TrackerEmptyState(
                        icon = Icons.Rounded.OndemandVideo,
                        title = "No short-form sessions yet",
                        subtitle = "Enable Short-Form Wellbeing in Accessibility Settings to measure Shorts & Reels."
                    )
                }
            } else {
                items(recentSessions) { s ->
                    val feed = s["feedType"]?.toString() ?: "SHORTS"
                    val durSec = (((s["durationMs"] as? Number)?.toLong() ?: 0L) / 1000L).toInt()
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                        )
                    ) {
                        ListItem(
                            headlineContent = { Text(feed) },
                            supportingContent = { Text("Scrolls: ${s["observedScrolls"] ?: 0}") },
                            trailingContent = {
                                Text(
                                    text = formatDurationSeconds(durSec),
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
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
fun SensorsScreen(
    navController: NavController,
    viewModel: TrackerViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val snap = state.sensorSnapshot
    val steps = (snap["dailySteps"] as? Number)?.toInt() ?: 0
    val compass = snap["compass"]?.toString() ?: "--"
    val lux = (snap["lightLux"] as? Number)?.toInt() ?: 0
    val proximity = snap["proximityCm"]?.toString() ?: "--"

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            TrackerTopBar(
                title = "Sensors & Steps",
                subtitle = "${state.availableSensors.size} hardware sensors detected",
                onBack = { navController.popBackStack() },
                actions = {
                    IconButton(onClick = { viewModel.refreshHardware() }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh sensors")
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
            if (!state.permissions.activityRecognition) {
                item {
                    TrackerInfoBanner(
                        text = "Activity Recognition permission needed for hardware step counting. Grant it in Permissions.",
                        accentColor = Color(0xFFD97706),
                        icon = Icons.Rounded.DirectionsWalk,
                        onClick = { navController.navigate(TrackerRoutes.PERMISSIONS) }
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TrackerKpiCard(
                        label = "Daily Steps",
                        value = "$steps",
                        subtitle = "Hardware step counter",
                        icon = Icons.Rounded.DirectionsWalk,
                        accentColor = Color(0xFF16A34A),
                        modifier = Modifier.weight(1f)
                    )
                    TrackerKpiCard(
                        label = "Environment",
                        value = "$lux lx",
                        subtitle = "Compass: $compass · Prox: $proximity",
                        icon = Icons.Rounded.Sensors,
                        accentColor = Color(0xFF0284C7),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item { TrackerSectionHeader(title = "Hardware Sensors (${state.availableSensors.size})") }
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    )
                ) {
                    Column {
                        state.availableSensors.take(25).forEachIndexed { idx, s ->
                            if (idx > 0) HorizontalDivider()
                            ListItem(
                                headlineContent = {
                                    Text(
                                        text = s["name"]?.toString() ?: "Sensor",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                supportingContent = {
                                    Text("${s["vendor"] ?: "Unknown"} · ${s["powerMa"] ?: 0} mA")
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ConnectivityScreen(
    navController: NavController,
    viewModel: TrackerViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val conn = state.connectivitySnapshot
    val wifi = conn["wifi"] as? Map<*, *> ?: emptyMap<String, Any>()
    val bt = conn["bluetooth"] as? Map<*, *> ?: emptyMap<String, Any>()
    val activeTransport = conn["activeTransport"]?.toString() ?: "Unknown"

    val vpnLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            viewModel.toggleVpnMonitor(true)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            TrackerTopBar(
                title = "Connectivity & Network",
                subtitle = "Transport: $activeTransport",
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TrackerKpiCard(
                        label = "Wi-Fi",
                        value = if (wifi["connected"] == true) "Connected" else "Offline",
                        subtitle = wifi["ssid"]?.toString() ?: "No active SSID",
                        icon = Icons.Rounded.WifiTethering,
                        accentColor = Color(0xFF0284C7),
                        modifier = Modifier.weight(1f)
                    )
                    TrackerKpiCard(
                        label = "Bluetooth",
                        value = if (bt["enabled"] == true) "On" else "Off",
                        subtitle = "${bt["bondedCount"] ?: 0} paired devices",
                        icon = Icons.Rounded.VpnKey,
                        accentColor = Color(0xFF7C3AED),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    )
                ) {
                    ListItem(
                        headlineContent = { Text("Local VPN API Monitor") },
                        supportingContent = {
                            Text(
                                if (state.vpnRunning) {
                                    "Capturing outbound HTTP/HTTPS SNI endpoints (${state.vpnRequests.size} queued)"
                                } else {
                                    "Disabled · Enable to inspect outbound app endpoints locally"
                                }
                            )
                        },
                        trailingContent = {
                            Switch(
                                checked = state.vpnRunning,
                                onCheckedChange = { enable ->
                                    if (enable) {
                                        val prep = viewModel.prepareVpnIntent()
                                        if (prep != null) {
                                            vpnLauncher.launch(prep)
                                        } else {
                                            viewModel.toggleVpnMonitor(true)
                                        }
                                    } else {
                                        viewModel.toggleVpnMonitor(false)
                                    }
                                }
                            )
                        }
                    )
                }
            }

            item {
                TrackerSectionHeader(
                    title = "Captured Network Endpoints (${state.vpnRequests.size})",
                    actionLabel = if (state.vpnRequests.isNotEmpty()) "Clear" else null,
                    onAction = { viewModel.clearVpnRequests() }
                )
            }
            if (state.vpnRequests.isEmpty()) {
                item {
                    TrackerEmptyState(
                        icon = Icons.Rounded.WifiTethering,
                        title = "No API requests captured",
                        subtitle = "Enable Local VPN API Monitor above to record outbound endpoints."
                    )
                }
            } else {
                items(state.vpnRequests.take(30)) { req ->
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                        )
                    ) {
                        ListItem(
                            headlineContent = {
                                Text(
                                    text = "${req["method"] ?: "TLS"} ${req["host"] ?: req["url"] ?: ""}",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            supportingContent = {
                                Text(req["packageName"]?.toString() ?: "Unknown app")
                            }
                        )
                    }
                }
            }
        }
    }
}
