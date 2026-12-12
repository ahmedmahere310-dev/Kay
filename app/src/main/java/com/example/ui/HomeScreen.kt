package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Accessibility
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.input.ActivityLogEntry
import com.example.server.ConnectedClient
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralRed
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.DarkBorder
import com.example.ui.theme.DarkCard
import com.example.ui.theme.DarkDeck
import com.example.ui.theme.NeonEmerald
import com.example.ui.theme.TechBlue
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(viewModel: TouchKeyViewModel) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(if (state.isServerRunning) NeonEmerald else CoralRed)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "TOUCHKEY",
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.5.sp,
                            color = TextPrimary
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "WIRELESS",
                            fontWeight = FontWeight.Light,
                            letterSpacing = 1.sp,
                            color = CyanPrimary,
                            fontSize = 12.sp
                        )
                    }
                },
                actions = {
                    val statusText = if (state.isServerRunning) "SERVER ONLINE" else "SERVER OFFLINE"
                    val statusColor = if (state.isServerRunning) NeonEmerald else TextMuted
                    Surface(
                        color = statusColor.copy(alpha = 0.15f),
                        shape = RoundedCornerShape(16.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, statusColor.copy(alpha = 0.4f)),
                        modifier = Modifier.padding(end = 12.dp)
                    ) {
                        Text(
                            text = statusText,
                            color = statusColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = DarkDeck
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Tab Selector
            val tabs = listOf("Dashboard", "Live Events (${state.eventLogs.size})", "System & Guide")
            ScrollableTabRow(
                selectedTabIndex = state.currentTab,
                containerColor = DarkDeck,
                contentColor = CyanPrimary,
                edgePadding = 16.dp
            ) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = state.currentTab == index,
                        onClick = { viewModel.setTab(index) },
                        text = {
                            Text(
                                text = title,
                                fontWeight = if (state.currentTab == index) FontWeight.Bold else FontWeight.Normal,
                                color = if (state.currentTab == index) CyanPrimary else TextSecondary
                            )
                        }
                    )
                }
            }

            when (state.currentTab) {
                0 -> DashboardTab(state = state, viewModel = viewModel, context = context)
                1 -> LiveLogsTab(state = state, onClearLogs = { viewModel.clearLogs() })
                2 -> SystemGuideTab(state = state, viewModel = viewModel, context = context)
            }
        }
    }

    // QR Code Expanded Dialog
    if (state.isQrExpanded && state.serverUrl.isNotBlank()) {
        Dialog(onDismissRequest = { viewModel.setQrExpanded(false) }) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = DarkCard,
                border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
                modifier = Modifier.padding(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Scan with Second Device",
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        fontSize = 18.sp
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Open camera on laptop, tablet, or phone on the same Wi-Fi",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(20.dp))

                    val qrBitmap = remember(state.serverUrl) {
                        QrCodeGenerator.generateQrBitmap(state.serverUrl, size = 600)
                    }
                    if (qrBitmap != null) {
                        Box(
                            modifier = Modifier
                                .size(260.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(DarkDeck)
                                .border(1.dp, CyanPrimary, RoundedCornerShape(12.dp))
                                .padding(12.dp)
                        ) {
                            Image(
                                bitmap = qrBitmap,
                                contentDescription = "QR Code to connect",
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = state.serverUrl,
                        fontFamily = FontFamily.Monospace,
                        color = CyanPrimary,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    Button(
                        onClick = { viewModel.setQrExpanded(false) },
                        colors = ButtonDefaults.buttonColors(containerColor = CyanPrimary, contentColor = Color(0xFF090C12)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Close", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    // Native System Mouse & Keyboard Driver Setup Dialog
    if (state.isDriverDialogVisible) {
        SystemDriverSetupDialog(
            state = state,
            viewModel = viewModel,
            context = context,
            onDismiss = { viewModel.setDriverDialogVisible(false) }
        )
    }
}

@Composable
fun DashboardTab(
    state: TouchKeyUiState,
    viewModel: TouchKeyViewModel,
    context: Context
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Native System Mouse & Keyboard Driver Banner (Shizuku / Cable Mode)
        if (!state.capabilities.systemDriverConnected) {
            item {
                Surface(
                    color = TechBlue.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(12.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, TechBlue.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth().testTag("system_driver_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Usb, contentDescription = null, tint = CyanPrimary, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("System Mouse & Keyboard (Shizuku)", fontWeight = FontWeight.Bold, color = TextPrimary, fontSize = 13.sp)
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = if (state.capabilities.shizukuRunning) {
                                    "Shizuku detected! Tap Activate for 1-tap hardware mouse & keyboard in Wins 10 Simulator."
                                } else {
                                    "Connect via Shizuku (or Root / PC ADB) to drive system mouse & keyboard like a USB cable."
                                },
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = { viewModel.setDriverDialogVisible(true) },
                            colors = ButtonDefaults.buttonColors(containerColor = CyanPrimary, contentColor = Color(0xFF090C12)),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text("Activate", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Pointer Overlay Permission Alert Banner (required on Android 8 so synchronized cursor arrow is visible)
        if (!state.capabilities.overlayPermission) {
            item {
                Surface(
                    color = AmberWarning.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(12.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, AmberWarning.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Warning, contentDescription = null, tint = AmberWarning, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Mouse Cursor Overlay Hidden", fontWeight = FontWeight.Bold, color = TextPrimary, fontSize = 13.sp)
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text("Grant 'Display over other apps' so the mouse arrow appears on screen.", color = TextSecondary, fontSize = 11.sp)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = { viewModel.openOverlaySettings(context) },
                            colors = ButtonDefaults.buttonColors(containerColor = AmberWarning, contentColor = Color(0xFF090C12)),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text("Grant", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Accessibility Service Alert Banner
        if (!state.capabilities.accessibilityEnabled) {
            item {
                Surface(
                    color = CyanGlow,
                    shape = RoundedCornerShape(12.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, CyanPrimary.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Accessibility, contentDescription = null, tint = CyanPrimary, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Mouse Clicks Require Accessibility", fontWeight = FontWeight.Bold, color = TextPrimary, fontSize = 13.sp)
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text("Enable TouchKey in Accessibility Settings so trackpad taps click on screen.", color = TextSecondary, fontSize = 11.sp)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = { viewModel.openAccessibilitySettings(context) },
                            colors = ButtonDefaults.buttonColors(containerColor = CyanPrimary, contentColor = Color(0xFF090C12)),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text("Enable", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // 1. Server Hero Control Card
        item {
            ServerControlCard(
                isServerRunning = state.isServerRunning,
                onToggleServer = { viewModel.toggleServer() }
            )
        }

        // 2. Wi-Fi Connection URL & QR Card
        item {
            ConnectionUrlCard(
                serverUrl = state.serverUrl,
                isServerRunning = state.isServerRunning,
                pin = state.pairingPin,
                onExpandQr = { viewModel.setQrExpanded(true) },
                onRegeneratePin = { viewModel.regeneratePairing() },
                context = context
            )
        }

        // 3. System Input Engine Capabilities Overview
        item {
            CapabilitiesOverviewCard(
                state = state,
                viewModel = viewModel,
                context = context
            )
        }

        // 4. Connected Clients Card
        item {
            ConnectedClientsCard(
                clients = state.connectedClients,
                onDisconnect = { id -> viewModel.disconnectClient(id) }
            )
        }
    }
}

@Composable
fun ServerControlCard(
    isServerRunning: Boolean,
    onToggleServer: () -> Unit
) {
    val btnColor by animateColorAsState(
        targetValue = if (isServerRunning) CoralRed else CyanPrimary,
        label = "btnColor"
    )

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCard),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (isServerRunning) CyanPrimary.copy(alpha = 0.5f) else DarkBorder),
        modifier = Modifier.fillMaxWidth().testTag("server_control_card")
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = if (isServerRunning) "HOST ACTIVE & BROADCASTING" else "HOST IS OFFLINE",
                color = if (isServerRunning) CyanPrimary else TextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (isServerRunning) "Accepting wireless laptop keyboard & trackpad input" else "Press Start to launch embedded HTTP and WebSocket server",
                color = TextPrimary,
                fontSize = 14.sp,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(18.dp))

            Button(
                onClick = onToggleServer,
                colors = ButtonDefaults.buttonColors(
                    containerColor = btnColor,
                    contentColor = Color(0xFF090C12)
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("start_stop_server_button")
            ) {
                Icon(
                    imageVector = if (isServerRunning) Icons.Default.Stop else Icons.Default.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isServerRunning) "STOP SERVER" else "START SERVER",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.sp
                )
            }
        }
    }
}

@Composable
fun ConnectionUrlCard(
    serverUrl: String,
    isServerRunning: Boolean,
    pin: String,
    onExpandQr: () -> Unit,
    onRegeneratePin: () -> Unit,
    context: Context
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCard),
        border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
        modifier = Modifier.fillMaxWidth().testTag("connection_url_card")
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "CONNECTION DETAILS",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                if (isServerRunning) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(CyanGlow)
                            .clickable { onExpandQr() }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.QrCode,
                            contentDescription = "Expand QR",
                            tint = CyanPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Enlarge QR", color = CyanPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // URL Row
            Surface(
                color = DarkDeck,
                shape = RoundedCornerShape(10.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Local Web Client URL", color = TextMuted, fontSize = 11.sp)
                        Text(
                            text = if (isServerRunning) serverUrl else "Start server to generate URL",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = if (isServerRunning) CyanPrimary else TextMuted,
                            fontSize = 14.sp
                        )
                    }
                    if (isServerRunning) {
                        Row {
                            IconButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("TouchKey URL", serverUrl))
                                    Toast.makeText(context, "URL copied to clipboard", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "Copy URL", tint = TextSecondary, modifier = Modifier.size(18.dp))
                            }
                            IconButton(
                                onClick = {
                                    val sendIntent = Intent().apply {
                                        action = Intent.ACTION_SEND
                                        putExtra(Intent.EXTRA_TEXT, serverUrl)
                                        type = "text/plain"
                                    }
                                    context.startActivity(Intent.createChooser(sendIntent, "Share TouchKey URL"))
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Default.Share, contentDescription = "Share URL", tint = TextSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Security PIN and Small QR Preview Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // PIN Card
                Surface(
                    color = DarkDeck,
                    shape = RoundedCornerShape(10.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
                    modifier = Modifier.weight(1.3f)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Pairing PIN", color = TextMuted, fontSize = 11.sp)
                            IconButton(
                                onClick = onRegeneratePin,
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = "Regenerate PIN", tint = TextSecondary, modifier = Modifier.size(14.dp))
                            }
                        }
                        Text(
                            text = pin,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.ExtraBold,
                            color = TechBlue,
                            fontSize = 24.sp,
                            letterSpacing = 4.sp
                        )
                        Text(
                            text = "Used for authenticating browser",
                            color = TextMuted,
                            fontSize = 10.sp
                        )
                    }
                }

                // QR Preview Thumbnail
                Surface(
                    color = DarkDeck,
                    shape = RoundedCornerShape(10.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
                    modifier = Modifier
                        .weight(0.7f)
                        .clickable { if (isServerRunning) onExpandQr() }
                ) {
                    Box(
                        modifier = Modifier
                            .height(90.dp)
                            .padding(8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isServerRunning && serverUrl.isNotBlank()) {
                            val qr = remember(serverUrl) { QrCodeGenerator.generateQrBitmap(serverUrl, size = 180) }
                            if (qr != null) {
                                Image(
                                    bitmap = qr,
                                    contentDescription = "QR Code Thumbnail",
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        } else {
                            Icon(
                                imageVector = Icons.Default.QrCode,
                                contentDescription = null,
                                tint = TextMuted,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CapabilitiesOverviewCard(
    state: TouchKeyUiState,
    viewModel: TouchKeyViewModel,
    context: Context
) {
    val caps = state.capabilities

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCard),
        border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
        modifier = Modifier.fillMaxWidth().testTag("capabilities_overview_card")
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(
                text = "HOST INPUT ENGINES",
                color = TextSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
            Spacer(modifier = Modifier.height(12.dp))

            // Accessibility Status
            CapabilityRow(
                title = "Accessibility Gestures & Nav",
                subtitle = if (caps.accessibilityEnabled) "Active: Dispatches clicks, double taps, scroll, Home/Back" else "Disabled: Required for mouse clicks & navigation",
                isActive = caps.accessibilityEnabled,
                actionLabel = if (caps.accessibilityEnabled) "Enabled" else "Enable",
                onAction = { viewModel.openAccessibilitySettings(context) }
            )

            Spacer(modifier = Modifier.height(10.dp))

            // IME Status
            CapabilityRow(
                title = "TouchKey Virtual IME",
                subtitle = if (caps.imeSelected) "Selected: Full text & keycode injection active" else if (caps.imeEnabled) "Enabled: Switch to TouchKey for direct typing" else "Disabled: Required for global text input",
                isActive = caps.imeSelected || caps.imeEnabled,
                actionLabel = if (!caps.imeEnabled) "Enable IME" else if (!caps.imeSelected) "Switch IME" else "Ready",
                onAction = {
                    if (!caps.imeEnabled) viewModel.openImeSettings(context)
                    else viewModel.showImePicker(context)
                }
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Floating Pointer Overlay
            CapabilityRow(
                title = "On-Screen Pointer Overlay",
                subtitle = if (caps.overlayPermission) "Permission Granted: Visual cursor tracks trackpad" else "Permission needed to display on-screen mouse arrow",
                isActive = caps.overlayPermission,
                actionLabel = if (caps.overlayPermission) "Configured" else "Grant",
                onAction = { viewModel.openOverlaySettings(context) }
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Native System Mouse & Keyboard Driver (Shizuku / Root / PC ADB)
            CapabilityRow(
                title = "System Mouse & Keyboard (Cable Mode)",
                subtitle = if (caps.systemDriverConnected) {
                    "Connected (${caps.systemDriverMode}): OS-level mouse & hardware keyboard active"
                } else if (caps.shizukuRunning) {
                    "Shizuku ready — tap Setup to bind privileged driver in 1 tap"
                } else {
                    "Offline: Connect via Shizuku, Root, or PC ADB for Wins 10 Simulator & hardware keys"
                },
                isActive = caps.systemDriverConnected,
                actionLabel = if (caps.systemDriverConnected) caps.systemDriverMode else "Setup",
                onAction = { viewModel.setDriverDialogVisible(true) }
            )
        }
    }
}

@Composable
fun CapabilityRow(
    title: String,
    subtitle: String,
    isActive: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Surface(
        color = DarkDeck,
        shape = RoundedCornerShape(10.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (isActive) DarkBorder else AmberWarning.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (isActive) NeonEmerald else AmberWarning)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = title, fontWeight = FontWeight.Bold, color = TextPrimary, fontSize = 13.sp)
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(text = subtitle, color = TextSecondary, fontSize = 11.sp)
            }

            Spacer(modifier = Modifier.width(8.dp))

            OutlinedButton(
                onClick = onAction,
                shape = RoundedCornerShape(8.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, if (isActive) DarkBorder else CyanPrimary),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = if (isActive) TextSecondary else CyanPrimary
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.height(32.dp)
            ) {
                Text(actionLabel, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun ConnectedClientsCard(
    clients: List<ConnectedClient>,
    onDisconnect: (String) -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCard),
        border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
        modifier = Modifier.fillMaxWidth().testTag("connected_clients_card")
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "CONNECTED DEVICES (${clients.size})",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (clients.isEmpty()) {
                Surface(
                    color = DarkDeck,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Default.Devices,
                            contentDescription = null,
                            tint = TextMuted,
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "No wireless clients connected",
                            color = TextSecondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Open the URL above in a browser to connect",
                            color = TextMuted,
                            fontSize = 11.sp
                        )
                    }
                }
            } else {
                clients.forEach { client ->
                    Surface(
                        color = DarkDeck,
                        shape = RoundedCornerShape(10.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = client.clientName,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary,
                                    fontSize = 13.sp
                                )
                                Text(
                                    text = "${client.remoteAddress} • ${if (client.isAuthenticated) "Authenticated" else "Pending Auth"}",
                                    color = if (client.isAuthenticated) NeonEmerald else AmberWarning,
                                    fontSize = 11.sp
                                )
                            }
                            OutlinedButton(
                                onClick = { onDisconnect(client.id) },
                                shape = RoundedCornerShape(8.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, CoralRed.copy(alpha = 0.5f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = CoralRed),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.height(30.dp)
                            ) {
                                Text("Disconnect", fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LiveLogsTab(
    state: TouchKeyUiState,
    onClearLogs: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "REAL-TIME INPUT STREAM",
                color = TextSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
            OutlinedButton(
                onClick = onClearLogs,
                shape = RoundedCornerShape(8.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.height(30.dp)
            ) {
                Icon(Icons.Default.Delete, contentDescription = "Clear", modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Clear", fontSize = 11.sp)
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (state.eventLogs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(12.dp))
                    .background(DarkDeck),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Awaiting keyboard, trackpad, or touchbar events...",
                    color = TextMuted,
                    fontSize = 13.sp
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(12.dp))
                    .background(DarkDeck)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(state.eventLogs, key = { it.id }) { log ->
                    LogItemRow(log = log)
                }
            }
        }
    }
}

@Composable
fun LogItemRow(log: ActivityLogEntry) {
    val categoryColor = when (log.category) {
        "KEY_DOWN", "KEY_UP", "TEXT" -> CyanPrimary
        "CLICK", "SCROLL", "MOUSE" -> TechBlue
        "TOUCHBAR" -> AmberWarning
        "AUTH" -> NeonEmerald
        else -> TextSecondary
    }

    Surface(
        color = DarkCard,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = log.timestamp,
                fontFamily = FontFamily.Monospace,
                color = TextMuted,
                fontSize = 10.sp
            )
            Spacer(modifier = Modifier.width(8.dp))
            Surface(
                color = categoryColor.copy(alpha = 0.15f),
                shape = RoundedCornerShape(4.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, categoryColor.copy(alpha = 0.4f))
            ) {
                Text(
                    text = log.category,
                    color = categoryColor,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = log.summary, fontWeight = FontWeight.Bold, color = TextPrimary, fontSize = 12.sp)
                if (log.detail.isNotBlank()) {
                    Text(text = log.detail, color = TextSecondary, fontSize = 10.sp)
                }
            }
        }
    }
}

@Composable
fun SystemGuideTab(
    state: TouchKeyUiState,
    viewModel: TouchKeyViewModel,
    context: Context
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Pointer Configuration Card
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = DarkCard),
                border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text("POINTER & TRACKPAD SETTINGS", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Show On-Screen Floating Cursor", fontWeight = FontWeight.Bold, color = TextPrimary, fontSize = 13.sp)
                            Text("Displays visible mouse cursor on top of Android apps", color = TextSecondary, fontSize = 11.sp)
                        }
                        Switch(
                            checked = state.showFloatingCursor,
                            onCheckedChange = { viewModel.setFloatingCursor(it) },
                            colors = SwitchDefaults.colors(checkedThumbColor = CyanPrimary, checkedTrackColor = CyanGlow)
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Text("Pointer Sensitivity (${String.format("%.1f", state.pointerSensitivity)}x)", fontWeight = FontWeight.Bold, color = TextPrimary, fontSize = 13.sp)
                    Slider(
                        value = state.pointerSensitivity,
                        onValueChange = { viewModel.setSensitivity(it) },
                        valueRange = 0.5f..2.5f,
                        colors = SliderDefaults.colors(thumbColor = CyanPrimary, activeTrackColor = CyanPrimary)
                    )
                }
            }
        }

        // Architecture & Android Input Capabilities Guide
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = DarkCard),
                border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text("SYSTEM INPUT ARCHITECTURE", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Spacer(modifier = Modifier.height(12.dp))

                    GuideItem(
                        icon = Icons.Default.Accessibility,
                        title = "1. Android Accessibility Service (dispatchGesture)",
                        description = "Introduced in Android 7.0 (API 24+). Dispatches real taps, double taps, drag-and-drop, and scroll gestures at exact screen coordinates across ALL applications without requiring root privileges. Also handles global system actions (Home, Back, Recents, Notifications, Quick Settings)."
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    GuideItem(
                        icon = Icons.Default.Keyboard,
                        title = "2. Android InputMethodService (IME)",
                        description = "Standard Android software keyboard engine. Injects text, Arabic and international Unicode characters, backspace, and action keys (Enter/Search/Send) directly into active input fields."
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    GuideItem(
                        icon = Icons.Default.Layers,
                        title = "3. Floating Cursor Window (WindowManager)",
                        description = "Draws an on-screen hardware pointer overlay using SYSTEM_ALERT_WINDOW. Synchronizes with browser touchpad movements in real-time."
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    GuideItem(
                        icon = Icons.AutoMirrored.Filled.VolumeUp,
                        title = "4. AudioManager & MediaSession",
                        description = "Directly adjusts Android stream volume (Raise, Lower, Toggle Mute) and transmits media playback keys (Play/Pause, Next, Previous)."
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    GuideItem(
                        icon = Icons.Default.Usb,
                        title = "5. Shizuku & Native System Driver",
                        description = "Connects via Shizuku UserService (UID 2000) or PC ADB/Root to inject authentic SOURCE_MOUSE and SOURCE_KEYBOARD events into Android's InputManager—synchronized 1:1 with the floating cursor arrow for Wins 10 Simulator and emulators on Android 8+."
                    )
                }
            }
        }

        // Compatibility Matrix
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = DarkCard),
                border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text("COMPATIBILITY MATRIX", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Spacer(modifier = Modifier.height(10.dp))

                    Text("• Android 7.0 - 8.1 (API 24-27): Full gesture dispatch, IME, audio, HTTP/WS server.", color = TextSecondary, fontSize = 12.sp)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("• Android 9.0 - 13 (API 28-33): Cleartext HTTP enabled, lock screen global action, background execution limits managed via Foreground Service.", color = TextSecondary, fontSize = 12.sp)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("• Android 14 - 16+ (API 34-36): SpecialUse foreground service types, modern WindowInsets, edge-to-edge Compose UI.", color = TextSecondary, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
fun GuideItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String
) {
    Row(verticalAlignment = Alignment.Top) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(CyanGlow),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = CyanPrimary, modifier = Modifier.size(18.dp))
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column {
            Text(text = title, fontWeight = FontWeight.Bold, color = TextPrimary, fontSize = 13.sp)
            Spacer(modifier = Modifier.height(2.dp))
            Text(text = description, color = TextSecondary, fontSize = 11.sp, lineHeight = 16.sp)
        }
    }
}

@Composable
fun SystemDriverSetupDialog(
    state: TouchKeyUiState,
    viewModel: TouchKeyViewModel,
    context: Context,
    onDismiss: () -> Unit
) {
    val caps = state.capabilities
    val isConnected = caps.systemDriverConnected
    val mode = caps.systemDriverMode

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = DarkCard,
            border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
            modifier = Modifier.fillMaxWidth().testTag("system_driver_dialog")
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.Usb,
                        contentDescription = null,
                        tint = if (isConnected) NeonEmerald else CyanPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "System Mouse & Keyboard",
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        fontSize = 16.sp
                    )
                }

                // Status badge
                Surface(
                    color = if (isConnected) NeonEmerald.copy(alpha = 0.14f) else AmberWarning.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(8.dp),
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        if (isConnected) NeonEmerald.copy(alpha = 0.45f) else AmberWarning.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isConnected) Icons.Default.CheckCircle else Icons.Default.Info,
                            contentDescription = null,
                            tint = if (isConnected) NeonEmerald else AmberWarning,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = when {
                                isConnected -> "Connected ($mode) — Real mouse & hardware keyboard active (cursor stays synced)."
                                caps.shizukuRunning -> "Shizuku is running! Tap 'Connect via Shizuku' below to activate."
                                caps.shizukuInstalled -> "Shizuku is installed but stopped. Open Shizuku and start it first."
                                else -> "Offline — Use Shizuku (recommended), Root, or PC ADB to enable system input."
                            },
                            color = TextPrimary,
                            fontSize = 12.sp
                        )
                    }
                }

                // Option 1: Shizuku One-Tap (Recommended for non-root Android 8+)
                Button(
                    onClick = {
                        when {
                            caps.shizukuRunning -> {
                                viewModel.connectViaShizuku { ok, status ->
                                    val msg = when {
                                        ok -> "Connected via Shizuku ($status)!"
                                        status == "PERMISSION_DENIED" -> "Shizuku permission denied."
                                        status == "SHIZUKU_NOT_RUNNING" -> "Start Shizuku service first."
                                        else -> "Failed to bind Shizuku ($status)."
                                    }
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            }
                            caps.shizukuInstalled -> {
                                if (!viewModel.openShizukuApp()) {
                                    Toast.makeText(context, "Could not open Shizuku app.", Toast.LENGTH_SHORT).show()
                                }
                            }
                            else -> {
                                Toast.makeText(context, "Install & start Shizuku, or use PC ADB below.", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CyanPrimary, contentColor = Color(0xFF090C12)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().testTag("shizuku_connect_button")
                ) {
                    Icon(Icons.Default.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = when {
                            isConnected && mode.startsWith("SHIZUKU") -> "Shizuku Connected"
                            caps.shizukuRunning -> "Connect via Shizuku (1-Tap)"
                            caps.shizukuInstalled -> "Open Shizuku to Start"
                            else -> "Shizuku Not Installed"
                        },
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }

                // Option 2: Root Auto-Start
                OutlinedButton(
                    onClick = {
                        viewModel.tryRootSystemDriver { ok ->
                            val msg = if (ok) "System Driver started with Root!" else "Root not available on this device."
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                    modifier = Modifier.fillMaxWidth().testTag("root_autostart_button")
                ) {
                    Icon(Icons.Default.Security, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Auto-Start (Root)", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }

                // Option 3: PC ADB Fallback (clearly explained)
                Text(
                    text = "PC USB ADB Fallback (plain Termux cannot run this without ADB):",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )

                Surface(
                    color = DarkDeck,
                    shape = RoundedCornerShape(8.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Run from PC over USB ADB", color = TextMuted, fontSize = 10.sp)
                            Text(
                                text = state.adbActivationCommand,
                                fontFamily = FontFamily.Monospace,
                                color = CyanPrimary,
                                fontSize = 10.sp,
                                maxLines = 3
                            )
                        }
                        IconButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("TouchKey ADB Command", state.adbActivationCommand))
                                Toast.makeText(context, "PC ADB command copied", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy ADB Command", tint = CyanPrimary, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                // Bottom actions: Reconnect & Close
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            viewModel.reconnectSystemDriver { ok ->
                                val msg = if (ok) "Connected to System Driver!" else "Driver not running yet. Use Shizuku or PC ADB."
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, CyanPrimary),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = CyanPrimary),
                        modifier = Modifier.weight(1f).testTag("reconnect_driver_button")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Check / Connect", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }

                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(containerColor = DarkDeck, contentColor = TextPrimary),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(0.6f)
                    ) {
                        Text("Close", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
