package com.pitwatch.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pitwatch.app.protocol.LocalAccessMode
import com.pitwatch.app.protocol.ProtocolConstants
import com.pitwatch.app.protocol.TempScale
import com.pitwatch.app.protocol.TransportKind
import com.pitwatch.app.transport.ConnectionStage
import com.pitwatch.app.transport.TransportPreference
import com.pitwatch.app.ui.PitWatchUiState
import com.pitwatch.app.ui.PitWatchViewModel
import com.pitwatch.app.ui.theme.AppThemeMode
import com.pitwatch.app.ui.theme.PitCard
import com.pitwatch.app.ui.theme.PitColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeviceScreen(
    state: PitWatchUiState,
    viewModel: PitWatchViewModel,
    onRequestBlePermissionsOnly: () -> Unit,
    onRequestBlePermissionsAndScan: () -> Unit
) {
    val snap = state.snapshot
    var manualHost by rememberSaveable(state.savedConfig.lanHost) {
        mutableStateOf(state.savedConfig.lanHost.ifBlank { "" })
    }
    var manualPin by rememberSaveable(state.savedConfig.pin) {
        mutableStateOf(state.savedConfig.pin?.toString().orEmpty())
    }
    var manualDeviceId by rememberSaveable(state.savedConfig.deviceId) {
        mutableStateOf(state.savedConfig.deviceId.takeIf { it > 0 }?.toString().orEmpty())
    }
    var selectedSsid by rememberSaveable { mutableStateOf("") }
    var wifiKey by remember { mutableStateOf("") }
    var showWifiPassword by remember { mutableStateOf(false) }
    var showWifiSetup by rememberSaveable { mutableStateOf(false) }
    var showAdvanced by rememberSaveable { mutableStateOf(false) }

    val isConnected = snap.connectionStage == ConnectionStage.CONNECTED &&
        snap.activeTransport != TransportKind.NONE
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val pinFocusRequester = remember { FocusRequester() }
    val submitBlePin = {
        val pin = manualPin.toIntOrNull()
        if (!viewModel.connectBleWithPin(pin)) {
            onRequestBlePermissionsOnly()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
                .imePadding(),
            contentPadding = PaddingValues(vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // My Smoker Status + Units
            item {
                PitCard(radius = 18.dp, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .then(
                                        if (snap.pinRequired && !isConnected) {
                                            Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable {
                                                    coroutineScope.launch {
                                                        listState.animateScrollToItem(1)
                                                        runCatching { pinFocusRequester.requestFocus() }
                                                    }
                                                }
                                                .padding(vertical = 2.dp)
                                        } else {
                                            Modifier
                                        }
                                    )
                            ) {
                                val isBusy = snap.connectionStage in setOf(
                                    ConnectionStage.SCANNING,
                                    ConnectionStage.CONNECTING,
                                    ConnectionStage.AUTHENTICATING
                                )
                                val dotColor = when {
                                    isConnected -> PitColors.PitOk
                                    snap.pinRequired -> PitColors.Amber
                                    isBusy -> PitColors.Amber
                                    else -> PitColors.SurfaceBorder
                                }
                                val statusText = when {
                                    isConnected -> {
                                        val sigNote = snap.rssi?.let { " • ${signalStrengthWord(it)} signal" }.orEmpty()
                                        "Connected via ${snap.activeTransport.label}$sigNote"
                                    }
                                    isBusy -> snap.statusNote.ifBlank { snap.connectionStage.label }
                                    snap.statusNote.isNotBlank() &&
                                        snap.statusNote != "Idle" &&
                                        snap.statusNote != "Not connected" -> snap.statusNote
                                    else -> "Not connected"
                                }
                                val statusColor = when {
                                    isConnected -> PitColors.PitOk
                                    snap.pinRequired || isBusy -> PitColors.Amber
                                    else -> PitColors.TextSecondary
                                }
                                Box(modifier = Modifier.size(12.dp).background(dotColor, CircleShape))
                                Column {
                                    Text(snap.controllerName, style = MaterialTheme.typography.titleMedium, color = PitColors.TextPrimary)
                                    Text(
                                        text = statusText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = statusColor
                                    )
                                }
                            }

                            if (isConnected) {
                                OutlinedButton(
                                    onClick = { viewModel.disconnectSmoker() },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PitColors.CriticalRed)
                                ) {
                                    Text("Disconnect")
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (state.isDozeProtectionActive) {
                                    "Overnight Guard: Active"
                                } else {
                                    "Overnight Guard: Standby"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (state.isDozeProtectionActive) PitColors.PitOk else PitColors.TextSecondary
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TempScale.entries.forEach { sc ->
                                    FilterChip(
                                        selected = snap.scale == sc,
                                        onClick = { viewModel.setScale(sc) },
                                        label = { Text(sc.symbol) }
                                    )
                                }
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            AppThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = state.themeMode == mode,
                                    onClick = { viewModel.setThemeMode(mode) },
                                    label = { Text(mode.label, maxLines = 1) }
                                )
                            }
                        }
                    }
                }
            }

            // Highlighted PIN-Required Unblock Card whenever controller returns auth pin=1
            if (snap.pinRequired && !isConnected) {
                item {
                    LaunchedEffect(Unit) {
                        delay(120L)
                        listState.animateScrollToItem(1, scrollOffset = 0)
                        runCatching { pinFocusRequester.requestFocus() }
                    }
                    PitCard(
                        radius = 18.dp,
                        containerColor = PitColors.AmberHighlightBg,
                        borderColor = PitColors.Amber,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Rounded.Key, contentDescription = null, tint = PitColors.Amber)
                                Text(
                                    text = "4-Digit PIN Required",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = PitColors.Amber
                                )
                            }
                            Text(
                                text = "Your EGG Genius needs its 4-digit PIN to pair. Enter it below, or hold the button on your EGG Genius until its light flashes to enter pairing mode and tap Connect.",
                                style = MaterialTheme.typography.bodySmall,
                                color = PitColors.TextPrimary
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedTextField(
                                    value = manualPin,
                                    onValueChange = { manualPin = it.filter(Char::isDigit).take(4) },
                                    label = { Text("4-Digit PIN") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Number,
                                        imeAction = ImeAction.Done
                                    ),
                                    keyboardActions = KeyboardActions(
                                        onDone = {
                                            if (manualPin.length == 4) submitBlePin()
                                        }
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .focusRequester(pinFocusRequester)
                                )
                                Button(
                                    enabled = manualPin.length == 4,
                                    onClick = submitBlePin
                                ) {
                                    Text("Connect")
                                }
                            }
                        }
                    }
                }
            }

            // Find My Smoker + Simple Demo Toggle
            item {
                PitCard(radius = 18.dp, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Find My EGG Genius", style = MaterialTheme.typography.titleMedium, color = PitColors.TextPrimary)
                                Text("Searches nearby Bluetooth and home Wi-Fi", style = MaterialTheme.typography.labelSmall, color = PitColors.TextSecondary)
                            }
                            Button(
                                enabled = !snap.isDiscovering,
                                onClick = onRequestBlePermissionsAndScan
                            ) {
                                if (snap.isDiscovering) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Scanning")
                                } else {
                                    Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Search")
                                }
                            }
                        }

                        if (state.discoveredDevices.isEmpty()) {
                            Text(
                                text = if (snap.isDiscovering) {
                                    "Looking for nearby EGG Genius units..."
                                } else {
                                    "Make sure your EGG Genius is powered on, then tap Search."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = PitColors.TextSecondary
                            )
                        } else {
                            state.discoveredDevices.forEach { dev ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = PitColors.SurfaceElevated,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(dev.displayName, fontWeight = FontWeight.SemiBold, color = PitColors.TextPrimary)
                                            val sigPart = dev.rssi?.let { " • ${signalStrengthWord(it)} signal" }.orEmpty()
                                            Text(
                                                text = dev.transport.label + sigPart,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = PitColors.TextSecondary
                                            )
                                        }
                                        FilledTonalButton(onClick = {
                                            viewModel.connectDiscovered(dev, manualPin.toIntOrNull())
                                        }) {
                                            Text("Connect")
                                        }
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .toggleable(
                                    value = state.preference == TransportPreference.SIMULATOR,
                                    role = Role.Switch,
                                    onValueChange = { on ->
                                        if (on) {
                                            viewModel.setPreference(TransportPreference.SIMULATOR)
                                        } else {
                                            viewModel.disconnectSmoker()
                                        }
                                    }
                                )
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Try Without a Grill (Demo Mode)", color = PitColors.TextPrimary)
                                Text("Practice with a simulated fire and probes", style = MaterialTheme.typography.labelSmall, color = PitColors.TextSecondary)
                            }
                            Switch(checked = state.preference == TransportPreference.SIMULATOR, onCheckedChange = null)
                        }
                    }
                }
            }

            // Home Wi-Fi Setup (Collapsible)
            item {
                PitCard(radius = 18.dp, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .semantics {
                                    stateDescription = if (showWifiSetup) "Expanded" else "Collapsed"
                                }
                                .clickable { showWifiSetup = !showWifiSetup }
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.WifiFind, contentDescription = null, tint = PitColors.Amber)
                                Column {
                                    Text("Home Wi-Fi Setup", style = MaterialTheme.typography.titleMedium, color = PitColors.TextPrimary)
                                    Text("Connect your EGG Genius to your home network", style = MaterialTheme.typography.labelSmall, color = PitColors.TextSecondary)
                                }
                            }
                            Icon(
                                if (showWifiSetup) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = if (showWifiSetup) "Collapse Home Wi-Fi Setup" else "Expand Home Wi-Fi Setup",
                                tint = PitColors.TextSecondary
                            )
                        }

                        AnimatedVisibility(visible = showWifiSetup) {
                            val canControlHardware = isConnected && snap.activeTransport != TransportKind.SIMULATOR
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (snap.wifiConnected) {
                                    val sigStr = snap.wifiRssi?.let { " • ${signalStrengthWord(it)} signal" }.orEmpty()
                                    Text(
                                        text = "EGG Genius Wi-Fi: Connected$sigStr",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = PitColors.PitOk
                                    )
                                } else if (snap.wifiErrorCode != null && snap.wifiErrorCode != 0) {
                                    Text(
                                        text = "Couldn't join that Wi-Fi — double-check it's a 2.4 GHz network & password",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = PitColors.CriticalRed
                                    )
                                }

                                if (!canControlHardware) {
                                    Text(
                                        text = "Connect via Bluetooth first to scan nearby 2.4 GHz Wi-Fi networks.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = PitColors.Amber
                                    )
                                }

                                OutlinedButton(
                                    enabled = canControlHardware && !snap.isScanningWifi,
                                    onClick = { viewModel.scanControllerWifi() },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (snap.isScanningWifi) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text("Scanning Nearby Wi-Fi...")
                                    } else {
                                        Icon(Icons.Rounded.WifiFind, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Scan Available Wi-Fi Networks")
                                    }
                                }

                                if (snap.wifiScanResults.isNotEmpty()) {
                                    Text(
                                        text = "Tap a network to select it:",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = PitColors.TextSecondary
                                    )
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        snap.wifiScanResults.forEach { ap ->
                                            val isSelected = selectedSsid == ap.ssid
                                            val (signalLabel, signalColor) = when {
                                                ap.rssi >= -60 -> "Strong" to PitColors.PitOk
                                                ap.rssi >= -72 -> "Good" to PitColors.PitOk
                                                ap.rssi >= -82 -> "Fair" to PitColors.Amber
                                                else -> "Weak" to PitColors.TextSecondary
                                            }
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = if (isSelected) PitColors.Amber.copy(alpha = 0.14f) else PitColors.SurfaceElevated,
                                                border = if (isSelected) BorderStroke(1.dp, PitColors.Amber) else null,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .clickable { selectedSsid = ap.ssid }
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Icon(
                                                            Icons.Rounded.Wifi,
                                                            contentDescription = null,
                                                            tint = signalColor,
                                                            modifier = Modifier.size(20.dp)
                                                        )
                                                        Column {
                                                            Text(
                                                                text = ap.ssid,
                                                                fontWeight = FontWeight.SemiBold,
                                                                color = PitColors.TextPrimary
                                                            )
                                                            Text(
                                                                text = "$signalLabel signal",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = PitColors.TextSecondary
                                                            )
                                                        }
                                                    }
                                                    if (isSelected) {
                                                        Icon(
                                                            Icons.Rounded.CheckCircle,
                                                            contentDescription = "Selected",
                                                            tint = PitColors.Amber,
                                                            modifier = Modifier.size(20.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } else if (canControlHardware && !snap.isScanningWifi) {
                                    Text(
                                        text = "Tap Scan Available Wi-Fi Networks to see nearby 2.4 GHz networks, or type one below.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = PitColors.TextSecondary
                                    )
                                }

                                OutlinedTextField(
                                    value = selectedSsid,
                                    onValueChange = { selectedSsid = it },
                                    label = { Text("Wi-Fi Name (2.4 GHz)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = wifiKey,
                                    onValueChange = { wifiKey = it },
                                    label = { Text("Wi-Fi Password") },
                                    singleLine = true,
                                    visualTransformation = if (showWifiPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingIcon = {
                                        IconButton(onClick = { showWifiPassword = !showWifiPassword }) {
                                            Icon(
                                                imageVector = if (showWifiPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                contentDescription = if (showWifiPassword) "Hide password" else "Show password"
                                            )
                                        }
                                    },
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Password,
                                        imeAction = ImeAction.Done
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Button(
                                    enabled = canControlHardware && selectedSsid.isNotBlank(),
                                    onClick = {
                                        viewModel.provisionControllerWifi(selectedSsid, wifiKey)
                                        wifiKey = ""
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Save Wi-Fi to EGG Genius")
                                }
                            }
                        }
                    }
                }
            }

            // Advanced Settings
            item {
                PitCard(radius = 18.dp, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .semantics {
                                    stateDescription = if (showAdvanced) "Expanded" else "Collapsed"
                                }
                                .clickable { showAdvanced = !showAdvanced }
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Advanced Connection Settings",
                                style = MaterialTheme.typography.titleMedium,
                                color = PitColors.TextSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = if (showAdvanced) "Collapse Advanced Settings" else "Expand Advanced Settings",
                                tint = PitColors.TextSecondary
                            )
                        }

                        AnimatedVisibility(visible = showAdvanced) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (snap.controllerId > 0) {
                                    val ipPart = snap.controllerIp?.let { "  •  IP: $it" }.orEmpty()
                                    Text(
                                        text = "ID: ${snap.controllerId}  •  FW: ${snap.firmwareApp.ifBlank { "--" }}  •  PIN: ${snap.pin ?: "--"}$ipPart",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = PitColors.TextSecondary
                                    )
                                }

                                Text("Connection Mode", style = MaterialTheme.typography.labelMedium, color = PitColors.TextSecondary)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TransportPreference.entries.forEach { pref ->
                                        FilterChip(
                                            selected = state.preference == pref,
                                            onClick = {
                                                if (pref == TransportPreference.BLE_ONLY || pref == TransportPreference.AUTO) {
                                                    onRequestBlePermissionsOnly()
                                                }
                                                viewModel.setPreference(pref)
                                            },
                                            label = { Text(pref.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                        )
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = manualHost,
                                        onValueChange = { manualHost = it },
                                        label = { Text("IP Address") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                        modifier = Modifier.weight(1.4f)
                                    )
                                    OutlinedTextField(
                                        value = manualDeviceId,
                                        onValueChange = { manualDeviceId = it.filter(Char::isDigit) },
                                        label = { Text("Device ID") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Number,
                                            imeAction = ImeAction.Next
                                        ),
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                OutlinedTextField(
                                    value = manualPin,
                                    onValueChange = { manualPin = it.filter(Char::isDigit).take(4) },
                                    label = { Text("PIN (4 digits, if required)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Number,
                                        imeAction = ImeAction.Done
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    Button(
                                        enabled = manualHost.isNotBlank(),
                                        onClick = {
                                            viewModel.connectManualLan(
                                                host = manualHost,
                                                pin = manualPin.toIntOrNull(),
                                                deviceId = manualDeviceId.toIntOrNull() ?: snap.controllerId,
                                                isSoftAp = false
                                            )
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Connect IP")
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            manualHost = ProtocolConstants.SOFTAP_GATEWAY_IP
                                            viewModel.connectManualLan(
                                                host = ProtocolConstants.SOFTAP_GATEWAY_IP,
                                                pin = manualPin.toIntOrNull(),
                                                deviceId = manualDeviceId.toIntOrNull() ?: snap.controllerId,
                                                isSoftAp = true
                                            )
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Direct Wi-Fi")
                                    }
                                }

                                val accessLabel = when (snap.localAccessMode) {
                                    LocalAccessMode.OPEN -> "Open on Wi-Fi"
                                    LocalAccessMode.AUTHENTICATED -> "PIN Protected"
                                    LocalAccessMode.NONE -> "Off"
                                    null -> "Waiting on EGG Genius"
                                }
                                Text("Local Wi-Fi Sharing ($accessLabel)", style = MaterialTheme.typography.labelMedium, color = PitColors.TextSecondary)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    LocalAccessMode.entries.forEach { mode ->
                                        val label = when (mode) {
                                            LocalAccessMode.NONE -> "Off"
                                            LocalAccessMode.AUTHENTICATED -> "PIN Required"
                                            LocalAccessMode.OPEN -> "Open"
                                        }
                                        FilterChip(
                                            selected = snap.localAccessMode == mode,
                                            onClick = { viewModel.setLocalAccess(mode) },
                                            label = { Text(label) }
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
}

private fun signalStrengthWord(rssi: Int): String = when {
    rssi >= -60 -> "Strong"
    rssi >= -72 -> "Good"
    rssi >= -82 -> "Fair"
    else -> "Weak"
}
