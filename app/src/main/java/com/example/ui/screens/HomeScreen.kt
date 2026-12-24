package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.BotConfig
import com.example.core.GoogleSheetClient
import com.example.core.TdAuthUiState
import com.example.ui.MainViewModel
import com.example.ui.components.AppIcons
import com.example.ui.components.SectionCard
import com.example.ui.components.StatusBadge
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.EmeraldOk
import com.example.ui.theme.MonoFamily
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.RoseContainer
import com.example.ui.theme.RoseError
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SlateSurfaceHigh
import com.example.ui.theme.TextSecondary
import com.example.util.PermissionHelper

@Composable
fun HomeScreen(
    viewModel: MainViewModel,
    onOpenSheetTab: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val isRunning by viewModel.isServiceRunning.collectAsStateWithLifecycle()
    val perms by viewModel.permissions.collectAsStateWithLifecycle()
    val activeRow by viewModel.activeRow.collectAsStateWithLifecycle()
    val sheetConfig by viewModel.sheetConfig.collectAsStateWithLifecycle()
    val sheetSnap by viewModel.sheetSnapshot.collectAsStateWithLifecycle()
    val bots by viewModel.bots.collectAsStateWithLifecycle()
    val activeBotId by viewModel.activeBotId.collectAsStateWithLifecycle()
    val pendingWrites by viewModel.pendingWritesCount.collectAsStateWithLifecycle()
    val tgAuth by viewModel.tdAuthState.collectAsStateWithLifecycle()

    val hasScriptUrl = remember(sheetConfig.scriptUrl, sheetConfig.sheetUrl) {
        GoogleSheetClient.isAppsScriptUrl(sheetConfig.scriptUrl) ||
            GoogleSheetClient.isAppsScriptUrl(sheetConfig.sheetUrl)
    }
    val activeBot = remember(bots, activeBotId) {
        bots.firstOrNull { it.id == activeBotId } ?: bots.firstOrNull()
    }
    val nextFreeRow = remember(sheetSnap, sheetConfig.statusCompleteText, sheetConfig.statusCancelText) {
        GoogleSheetClient.findNextFreeRow(
            rows = sheetSnap.rows,
            statusColIndex = sheetSnap.resolvedColumns.statusIndex,
            completeText = sheetConfig.statusCompleteText,
            cancelText = sheetConfig.statusCancelText
        )
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { viewModel.refreshPermissions() }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 640.dp),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Branded Header
        item(key = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_fg_art),
                    contentDescription = "Sheet Pilot logo",
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = BotConfig.APP_NAME,
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Sheet Pilot · TDLib Floating Automation",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                StatusBadge(
                    text = if (isRunning) "ACTIVE" else "IDLE",
                    active = isRunning,
                    activeColor = EmeraldOk,
                    inactiveColor = TextSecondary
                )
            }
        }

        // One-tap Accessibility OFF banner
        if (!perms.accessibilityEnabled) {
            item(key = "banner_accessibility") {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { PermissionHelper.openAccessibilitySettings(context) }
                        .testTag("home_accessibility_banner"),
                    shape = RoundedCornerShape(14.dp),
                    color = AmberContainer,
                    border = BorderStroke(1.dp, AmberWarn.copy(alpha = 0.6f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Filled.Warning, contentDescription = null, tint = AmberWarn, modifier = Modifier.size(20.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Accessibility service is OFF",
                                style = MaterialTheme.typography.titleSmall,
                                color = AmberWarn
                            )
                            Text(
                                "Tap to enable auto-paste, auto-login, and reliable clipboard read.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text("Enable", style = MaterialTheme.typography.labelLarge, color = AmberWarn)
                    }
                }
            }
        }

        // Red warning when Apps Script URL is missing (sheet writing disabled)
        if (!hasScriptUrl) {
            item(key = "banner_script_missing") {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(onClick = onOpenSheetTab)
                        .testTag("home_script_warning_banner"),
                    shape = RoundedCornerShape(14.dp),
                    color = RoseContainer,
                    border = BorderStroke(1.dp, RoseError.copy(alpha = 0.6f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Filled.Warning, contentDescription = null, tint = RoseError, modifier = Modifier.size(20.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Sheet writing is OFF: add Script URL",
                                style = MaterialTheme.typography.titleSmall,
                                color = RoseError
                            )
                            Text(
                                "Tap to open the Sheet tab and paste your Apps Script /exec URL.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text("Fix", style = MaterialTheme.typography.labelLarge, color = RoseError)
                    }
                }
            }
        }

        // Hero Start/Stop Floating Button
        item(key = "hero") {
            val heroBorder by animateColorAsState(
                targetValue = if (isRunning) RoseError.copy(alpha = 0.55f) else NeonCyan.copy(alpha = 0.55f),
                label = "hero_border"
            )
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = SlateSurface,
                border = BorderStroke(1.dp, heroBorder)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                if (isRunning) {
                                    listOf(RoseError.copy(alpha = 0.14f), SlateSurface)
                                } else {
                                    listOf(NeonCyan.copy(alpha = 0.16f), ElectricViolet.copy(alpha = 0.14f))
                                }
                            )
                        )
                        .padding(18.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = if (isRunning) "Bubbles are live" else "Ready to launch",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (isRunning) {
                                        "Long-press ☯ bubble anytime to stop"
                                    } else {
                                        "Starts persistent overlay over other apps"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(if (isRunning) EmeraldOk else TextSecondary.copy(alpha = 0.4f))
                            )
                        }

                        Button(
                            onClick = { viewModel.toggleFloatingService(context) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("start_floating_button"),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isRunning) RoseError else NeonCyan,
                                contentColor = ObsidianBg
                            )
                        ) {
                            Icon(
                                imageVector = if (isRunning) AppIcons.StopSquare else Icons.Filled.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (isRunning) "Stop Floating" else "Start Floating",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    }
                }
            }
        }

        // Quick Status Tiles
        item(key = "metrics") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricTile(
                    label = "Active Row",
                    value = activeRow?.let { "#${it.sheetRow}" } ?: "—",
                    accent = NeonCyan,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "Next Free",
                    value = nextFreeRow?.let { "#$it" } ?: if (sheetSnap.rows.isEmpty()) "—" else "Full",
                    accent = ElectricViolet,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "Sheet Rows",
                    value = if (sheetSnap.dataRowCount > 0) "${sheetSnap.dataRowCount}" else "0",
                    accent = if (pendingWrites > 0) AmberWarn else EmeraldOk,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(4.dp))
            val tgLabel = when (tgAuth) {
                is TdAuthUiState.Ready -> "TG Online"
                is TdAuthUiState.Connecting -> "TG Connecting"
                else -> "TG Logged Out"
            }
            val botLabel = activeBot?.resolvedUsername?.takeIf { it.isNotBlank() }?.let { "@$it" }
                ?: activeBot?.name ?: "No bot"
            Text(
                text = "$tgLabel · $botLabel · ${if (pendingWrites > 0) "$pendingWrites write(s) queued" else sheetSnap.sourceLabel}",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        // Permission Checklist
        item(key = "permissions") {
            val grantedCount = remember(perms) {
                listOf(
                    perms.overlayGranted,
                    perms.accessibilityEnabled,
                    perms.notificationsGranted,
                    perms.batteryUnrestricted
                ).count { it }
            }
            SectionCard(
                title = "Permission Checklist",
                subtitle = if (perms.allGranted) "All 4 permissions ready" else "Tap any item to enable",
                icon = AppIcons.ShieldCheck,
                accent = if (perms.allGranted) EmeraldOk else AmberWarn,
                trailing = {
                    StatusBadge(text = "$grantedCount / 4", active = perms.allGranted)
                }
            ) {
                PermissionRow(
                    title = "Display over other apps",
                    detail = "Draws floating bubbles on top of browsers & apps",
                    granted = perms.overlayGranted,
                    onClick = { PermissionHelper.openOverlaySettings(context) },
                    testTag = "perm_overlay"
                )
                PermissionRow(
                    title = "Accessibility service",
                    detail = "Auto-paste, auto-login, and reliable clipboard reads",
                    granted = perms.accessibilityEnabled,
                    onClick = { PermissionHelper.openAccessibilitySettings(context) },
                    testTag = "perm_accessibility"
                )
                PermissionRow(
                    title = "Notifications",
                    detail = "Keeps the foreground service alive reliably",
                    granted = perms.notificationsGranted,
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            PermissionHelper.openAppDetails(context)
                        }
                    },
                    testTag = "perm_notifications"
                )
                PermissionRow(
                    title = "Battery unrestricted",
                    detail = "Prevents Android from killing bubbles in background",
                    granted = perms.batteryUnrestricted,
                    onClick = { PermissionHelper.openBatteryOptimizationSettings(context) },
                    testTag = "perm_battery"
                )
            }
        }

        // Redmi / MIUI / HyperOS Guidance Card
        item(key = "miui") {
            SectionCard(
                title = "Redmi / MIUI / HyperOS Tips",
                subtitle = "Keep bubbles alive after clearing recents",
                icon = AppIcons.Bolt,
                accent = ElectricViolet
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GuideStep("1", "Turn ON Autostart so the service survives swipes from recents.")
                    GuideStep("2", "Set Battery saver to \"No restrictions\".")
                    GuideStep("3", "Enable \"Display pop-up windows while running in background\".")
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { PermissionHelper.openMiuiAutostart(context) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("miui_autostart_button"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SlateBorder)
                    ) {
                        Text("Autostart", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = { PermissionHelper.openBatteryOptimizationSettings(context) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("miui_battery_button"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SlateBorder)
                    ) {
                        Text("Battery", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = { PermissionHelper.openMiuiPopupPermissions(context) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("miui_popup_button"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SlateBorder)
                    ) {
                        Text("Pop-up", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        // Compact Bubble Guide
        item(key = "legend") {
            SectionCard(
                title = "Bubble Quick Guide",
                icon = AppIcons.Layers,
                accent = NeonCyan
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BubbleLegend("☯", "Copy 6-digit 2FA code + countdown · Long-press to stop")
                    BubbleLegend("👥", "Next row + auto-paste + Log in + tap Col A + bot commands")
                    BubbleLegend("🔒", "Copy 2FA secret (and send to bot if enabled)")
                    BubbleLegend("📨", "Send EXACT clipboard to bot & sheet · switches ❎ → ✅")
                    BubbleLegend("❎ / ✅", "Clear chips & close active row with timestamp")
                }
            }
        }

        item(key = "spacer") { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun MetricTile(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = SlateSurfaceHigh,
        border = BorderStroke(1.dp, SlateBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            Text(value, style = MaterialTheme.typography.headlineSmall.copy(fontFamily = MonoFamily), color = accent)
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    detail: String,
    granted: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(12.dp),
        color = SlateSurfaceHigh,
        border = BorderStroke(1.dp, if (granted) EmeraldOk.copy(alpha = 0.35f) else SlateBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(if (granted) EmeraldOk.copy(alpha = 0.16f) else AmberWarn.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (granted) Icons.Filled.Check else Icons.Filled.Warning,
                    contentDescription = if (granted) "Granted" else "Needs permission",
                    tint = if (granted) EmeraldOk else AmberWarn,
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
            Text(
                text = if (granted) "OK" else "Enable",
                style = MaterialTheme.typography.labelMedium,
                color = if (granted) EmeraldOk else NeonCyan
            )
        }
    }
}

@Composable
private fun GuideStep(number: String, text: String) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(ElectricViolet.copy(alpha = 0.2f)),
            contentAlignment = Alignment.Center
        ) {
            Text(number, style = MaterialTheme.typography.labelSmall, color = ElectricViolet)
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}

@Composable
private fun BubbleLegend(emoji: String, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(text = emoji, fontSize = 18.sp, modifier = Modifier.width(42.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
