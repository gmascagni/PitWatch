package com.pitwatch.app.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.SettingsInputAntenna
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pitwatch.app.service.ActiveAlarm
import com.pitwatch.app.ui.screens.AlarmsScreen
import com.pitwatch.app.ui.screens.DashboardScreen
import com.pitwatch.app.ui.screens.DeviceScreen
import com.pitwatch.app.ui.screens.GraphScreen
import com.pitwatch.app.ui.screens.GuidesRecipesScreen
import com.pitwatch.app.ui.theme.PitColors

enum class PitDestination(val label: String, val icon: ImageVector) {
    PIT("Pit", Icons.Rounded.LocalFireDepartment),
    GRAPH("Graph", Icons.AutoMirrored.Rounded.ShowChart),
    ALARMS("Alarms", Icons.Rounded.NotificationsActive),
    GUIDES("Guides", Icons.AutoMirrored.Rounded.MenuBook),
    DEVICE("EGG Genius", Icons.Rounded.SettingsInputAntenna)
}

@Composable
fun PitWatchApp(
    viewModel: PitWatchViewModel,
    windowSizeClass: WindowSizeClass,
    onRequestBlePermissionsOnly: () -> Unit,
    onRequestBlePermissionsAndScan: () -> Unit,
    onRequestNotifications: () -> Unit,
    onRequestBatteryUnrestricted: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenFullScreenIntentSettings: () -> Unit,
    onPickRingtone: () -> Unit,
    onShareFile: (Uri, String) -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val banner by viewModel.statusBanner.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var destination by rememberSaveable { mutableStateOf(PitDestination.PIT) }

    val twoPane = windowSizeClass.widthSizeClass != WindowWidthSizeClass.Compact
    val useRail = windowSizeClass.widthSizeClass == WindowWidthSizeClass.Expanded

    BackHandler(enabled = destination != PitDestination.PIT) {
        destination = PitDestination.PIT
    }

    LaunchedEffect(banner) {
        val msg = banner
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusBanner()
        }
    }

    val navColors = NavigationBarItemDefaults.colors(
        indicatorColor = PitColors.Ember.copy(alpha = 0.16f),
        selectedIconColor = PitColors.Ember,
        selectedTextColor = PitColors.TextPrimary,
        unselectedIconColor = PitColors.TextSecondary,
        unselectedTextColor = PitColors.TextSecondary
    )

    val railColors = NavigationRailItemDefaults.colors(
        indicatorColor = PitColors.Ember.copy(alpha = 0.16f),
        selectedIconColor = PitColors.Ember,
        selectedTextColor = PitColors.TextPrimary,
        unselectedIconColor = PitColors.TextSecondary,
        unselectedTextColor = PitColors.TextSecondary
    )

    Scaffold(
        containerColor = PitColors.Background,
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = PitColors.SurfaceElevated,
                    contentColor = PitColors.TextPrimary,
                    actionColor = PitColors.Ember
                )
            }
        },
        bottomBar = {
            if (!useRail) {
                Column {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = PitColors.SurfaceBorder.copy(alpha = 0.65f)
                    )
                    NavigationBar(containerColor = PitColors.Surface) {
                        PitDestination.entries.forEach { dest ->
                            NavigationBarItem(
                                selected = destination == dest,
                                onClick = { destination = dest },
                                colors = navColors,
                                icon = {
                                    NavIconWithBadge(dest, alarmCount = state.activeAlarms.size)
                                },
                                label = { Text(dest.label) }
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (useRail) {
                NavigationRail(
                    containerColor = PitColors.Surface,
                    modifier = Modifier.fillMaxHeight()
                ) {
                    Spacer(Modifier.size(8.dp))
                    PitDestination.entries.forEach { dest ->
                        NavigationRailItem(
                            selected = destination == dest,
                            onClick = { destination = dest },
                            colors = railColors,
                            icon = { NavIconWithBadge(dest, alarmCount = state.activeAlarms.size) },
                            label = { Text(dest.label) }
                        )
                    }
                }
                VerticalDivider(
                    thickness = 1.dp,
                    color = PitColors.SurfaceBorder.copy(alpha = 0.65f)
                )
            }

            Column(modifier = Modifier.fillMaxSize()) {
                state.activeAlarms.firstOrNull()?.let { activeAlarm ->
                    GlobalActiveAlarmBanner(
                        alarm = activeAlarm,
                        extraCount = (state.activeAlarms.size - 1).coerceAtLeast(0),
                        onAcknowledge = viewModel::acknowledgeAllAlarms,
                        onSnooze = { viewModel.snoozeAllAlarms(5) }
                    )
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    Crossfade(
                        targetState = destination,
                        animationSpec = tween(durationMillis = 180),
                        label = "tabCrossfade"
                    ) { currentDest ->
                        when (currentDest) {
                            PitDestination.PIT -> DashboardScreen(
                                state = state,
                                viewModel = viewModel,
                                twoPane = twoPane,
                                onNavigate = { destination = it }
                            )
                            PitDestination.GRAPH -> GraphScreen(
                                state = state,
                                viewModel = viewModel,
                                onShareFile = onShareFile
                            )
                            PitDestination.ALARMS -> AlarmsScreen(
                                state = state,
                                viewModel = viewModel,
                                onRequestNotifications = onRequestNotifications,
                                onRequestBatteryUnrestricted = onRequestBatteryUnrestricted,
                                onOpenExactAlarmSettings = onOpenExactAlarmSettings,
                                onOpenFullScreenIntentSettings = onOpenFullScreenIntentSettings,
                                onPickRingtone = onPickRingtone
                            )
                            PitDestination.GUIDES -> GuidesRecipesScreen(
                                state = state,
                                viewModel = viewModel,
                                onShareFile = onShareFile,
                                onNavigate = { destination = it }
                            )
                            PitDestination.DEVICE -> DeviceScreen(
                                state = state,
                                viewModel = viewModel,
                                onRequestBlePermissionsOnly = onRequestBlePermissionsOnly,
                                onRequestBlePermissionsAndScan = onRequestBlePermissionsAndScan
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GlobalActiveAlarmBanner(
    alarm: ActiveAlarm,
    extraCount: Int,
    onAcknowledge: () -> Unit,
    onSnooze: () -> Unit
) {
    Surface(
        color = Color(0xFF4F1010),
        shape = RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    tint = PitColors.CriticalRed
                )
                Column(modifier = Modifier.weight(1f)) {
                    val title = if (extraCount > 0) "${alarm.title} (+$extraCount more)" else alarm.title
                    Text(title, fontWeight = FontWeight.Bold, color = Color.White)
                    Text(
                        alarm.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFFD6D6)
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = onAcknowledge,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PitColors.CriticalRedFill,
                        contentColor = Color.White
                    ),
                    modifier = Modifier.weight(1.4f)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.VolumeOff, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Stop & Silence", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = onSnooze,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Snooze 5m", color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun NavIconWithBadge(dest: PitDestination, alarmCount: Int) {
    if (dest == PitDestination.ALARMS && alarmCount > 0) {
        BadgedBox(badge = { Badge { Text(alarmCount.toString()) } }) {
            Icon(dest.icon, contentDescription = dest.label)
        }
    } else {
        Icon(dest.icon, contentDescription = dest.label)
    }
}
