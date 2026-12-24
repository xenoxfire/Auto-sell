package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.BotConfig
import com.example.ui.MainViewModel
import com.example.ui.components.AppIcons
import com.example.ui.components.SectionCard
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.EmeraldOk
import com.example.ui.theme.MonoFamily
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateSurfaceHigh
import com.example.ui.theme.TextSecondary
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(viewModel: MainViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var newKeyInput by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 640.dp),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "header") {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "Auto actions, reply chips, floating bubbles, 2FA options, and timeouts.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }

        // Auto Actions Card (Item 1 & 2)
        item(key = "auto_actions") {
            SectionCard(
                title = "Auto Actions",
                subtitle = "Event-driven Accessibility clicking & filling with short retry",
                icon = AppIcons.Bolt,
                accent = EmeraldOk
            ) {
                ToggleRow(
                    title = "Auto-tap \"Log in\" after 👥 paste",
                    subtitle = "Clicks matching button with gesture fallback",
                    checked = settings.autoTapLoginEnabled,
                    onCheckedChange = { viewModel.updateSettings(settings.copy(autoTapLoginEnabled = it)) },
                    testTag = "auto_tap_login_switch"
                )
                ToggleRow(
                    title = "Auto-tap Column A text after Log in",
                    subtitle = "Waits for page load and taps matching text",
                    checked = settings.autoTapColAEnabled,
                    enabled = settings.autoTapLoginEnabled,
                    onCheckedChange = { viewModel.updateSettings(settings.copy(autoTapColAEnabled = it)) },
                    testTag = "auto_tap_cola_switch"
                )
                OutlinedTextField(
                    value = settings.loginButtonNames,
                    onValueChange = { viewModel.updateSettings(settings.copy(loginButtonNames = it)) },
                    label = { Text("Log in button names (comma separated)") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
                SliderRow(
                    label = "Auto-login safety limit",
                    value = settings.autoLoginTimeoutSec,
                    range = 3f..30f,
                    unit = "s",
                    accent = EmeraldOk,
                    onChange = { viewModel.updateSettings(settings.copy(autoLoginTimeoutSec = it)) }
                )

                ToggleRow(
                    title = "Auto-fill \"Full name\" & tap \"Next\"",
                    subtitle = "Triggers when bot reply contains Login",
                    checked = settings.autoFillFullNameEnabled,
                    onCheckedChange = { viewModel.updateSettings(settings.copy(autoFillFullNameEnabled = it)) },
                    testTag = "auto_fill_fullname_switch"
                )
                ToggleRow(
                    title = "Fallback to first empty field",
                    subtitle = "Only used if no labeled \"Full name\" field appears",
                    checked = settings.fallbackToFirstEmptyField,
                    enabled = settings.autoFillFullNameEnabled,
                    onCheckedChange = { viewModel.updateSettings(settings.copy(fallbackToFirstEmptyField = it)) },
                    testTag = "fallback_empty_field_switch"
                )
                OutlinedTextField(
                    value = settings.fullNameFieldLabels,
                    onValueChange = { viewModel.updateSettings(settings.copy(fullNameFieldLabels = it)) },
                    label = { Text("Full name field labels (comma separated)") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
                OutlinedTextField(
                    value = settings.nextButtonNames,
                    onValueChange = { viewModel.updateSettings(settings.copy(nextButtonNames = it)) },
                    label = { Text("Next button names (comma separated)") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
                SliderRow(
                    label = "Full name wait limit",
                    value = settings.fullNameTimeoutSec,
                    range = 3f..30f,
                    unit = "s",
                    accent = NeonCyan,
                    onChange = { viewModel.updateSettings(settings.copy(fullNameTimeoutSec = it)) }
                )
            }
        }

        // Show Keys List (Bot Replies -> Chips)
        item(key = "show_keys") {
            SectionCard(
                title = "Show Keys (Reply Chips)",
                subtitle = "Only monospace values for these keys appear beside bubbles.",
                icon = AppIcons.CodeBlock,
                accent = NeonCyan,
                trailing = {
                    TextButton(onClick = {
                        viewModel.updateSettings(settings.copy(showKeys = BotConfig.DEFAULT_SHOW_KEYS))
                    }) { Text("Reset") }
                }
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    settings.showKeys.forEach { key ->
                        InputChip(
                            selected = true,
                            onClick = {
                                viewModel.updateSettings(
                                    settings.copy(showKeys = settings.showKeys.filterNot { it == key })
                                )
                            },
                            label = {
                                Text(
                                    text = BotConfig.displayLabelFor(key),
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFamily)
                                )
                            },
                            trailingIcon = {
                                Icon(Icons.Filled.Close, contentDescription = "Remove $key", modifier = Modifier.size(16.dp))
                            },
                            colors = InputChipDefaults.inputChipColors(
                                selectedContainerColor = NeonCyan.copy(alpha = 0.16f),
                                selectedLabelColor = NeonCyan,
                                selectedTrailingIconColor = NeonCyan
                            )
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newKeyInput,
                        onValueChange = { newKeyInput = it },
                        label = { Text("Add key (e.g. Roll)") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("show_key_input"),
                        shape = RoundedCornerShape(12.dp)
                    )
                    Button(
                        onClick = {
                            val clean = newKeyInput.trim()
                            if (clean.isNotEmpty() && settings.showKeys.none { it.equals(clean, ignoreCase = true) }) {
                                viewModel.updateSettings(settings.copy(showKeys = settings.showKeys + clean))
                                newKeyInput = ""
                            }
                        },
                        modifier = Modifier
                            .height(52.dp)
                            .testTag("add_show_key_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = ObsidianBg)
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "Add key")
                    }
                }
            }
        }

        // Bubble Size, Opacity & Show 🔒 Switch
        item(key = "bubbles") {
            SectionCard(
                title = "Floating Bubbles",
                subtitle = "Changes apply live while floating",
                icon = AppIcons.Layers,
                accent = ElectricViolet
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = ObsidianBg,
                    border = BorderStroke(1.dp, SlateBorder)
                ) {
                    val previewItems = buildList {
                        add("☯" to NeonCyan)
                        add("👥" to ElectricViolet)
                        if (settings.showLockBubble) add("🔒" to AmberWarn)
                        add("📨" to Color(0xFF38BDF8))
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 14.dp)
                            .alpha(settings.bubbleOpacity),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        previewItems.forEach { (emoji, ring) ->
                            Box(
                                modifier = Modifier
                                    .size(settings.bubbleSizeDp.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xEB0B0F1A))
                                    .border(2.dp, ring, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(text = emoji, fontSize = (settings.bubbleSizeDp * 0.40f).sp)
                            }
                        }
                    }
                }

                ToggleRow(
                    title = "Show 🔒 bubble",
                    subtitle = "Hide if you only use ☯ for 6-digit TOTP codes",
                    checked = settings.showLockBubble,
                    onCheckedChange = { viewModel.updateSettings(settings.copy(showLockBubble = it)) },
                    testTag = "show_lock_bubble_switch"
                )

                SliderRow(
                    label = "Bubble Size",
                    value = settings.bubbleSizeDp,
                    range = BotConfig.MIN_BUBBLE_SIZE_DP.toFloat()..BotConfig.MAX_BUBBLE_SIZE_DP.toFloat(),
                    unit = " dp",
                    accent = NeonCyan,
                    onChange = { viewModel.updateSettings(settings.copy(bubbleSizeDp = it)) }
                )

                Column {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Bubble Opacity", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${(settings.bubbleOpacity * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFamily),
                            color = ElectricViolet
                        )
                    }
                    Slider(
                        value = settings.bubbleOpacity,
                        onValueChange = { viewModel.updateSettings(settings.copy(bubbleOpacity = it)) },
                        valueRange = BotConfig.MIN_BUBBLE_OPACITY..BotConfig.MAX_BUBBLE_OPACITY,
                        colors = SliderDefaults.colors(thumbColor = ElectricViolet, activeTrackColor = ElectricViolet),
                        modifier = Modifier.testTag("bubble_opacity_slider")
                    )
                }
            }
        }

        // 2FA Options (Copy + Send simultaneously, optional confirmation)
        item(key = "tfa") {
            SectionCard(
                title = "2FA Option",
                icon = Icons.Filled.Lock,
                accent = AmberWarn
            ) {
                ToggleRow(
                    title = "Send 2FA secret to bot",
                    subtitle = if (settings.send2faToBot) {
                        "ON: tapping 🔒 copies the secret AND sends it to the bot at the same time."
                    } else {
                        "OFF (default): tapping 🔒 only copies the active row's 2FA secret."
                    },
                    checked = settings.send2faToBot,
                    onCheckedChange = { viewModel.updateSettings(settings.copy(send2faToBot = it)) },
                    accent = AmberWarn,
                    testTag = "send_2fa_switch"
                )
                ToggleRow(
                    title = "Ask before sending",
                    subtitle = "Show a confirmation dialog before 🔒 sends the secret to the bot",
                    checked = settings.askBeforeSending2fa,
                    enabled = settings.send2faToBot,
                    onCheckedChange = { viewModel.updateSettings(settings.copy(askBeforeSending2fa = it)) },
                    accent = AmberWarn,
                    testTag = "ask_before_send_2fa_switch"
                )
            }
        }

        // Network Timeouts
        item(key = "timeouts") {
            SectionCard(
                title = "Timeouts",
                subtitle = "Bot reply chaining is event-driven; timeout is a safety net",
                icon = Icons.Filled.Settings,
                accent = NeonCyan
            ) {
                SliderRow(
                    label = "Bot Reply Safety Timeout",
                    value = settings.botReplyTimeoutSec,
                    range = 15f..120f,
                    unit = "s",
                    accent = NeonCyan,
                    onChange = { viewModel.updateSettings(settings.copy(botReplyTimeoutSec = it)) }
                )
                SliderRow(
                    label = "Sheet Request Timeout",
                    value = settings.sheetTimeoutSec,
                    range = 8f..45f,
                    unit = "s",
                    accent = ElectricViolet,
                    onChange = { viewModel.updateSettings(settings.copy(sheetTimeoutSec = it)) }
                )
            }
        }

        item(key = "about") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = SlateSurfaceHigh,
                border = BorderStroke(1.dp, SlateBorder)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(BotConfig.APP_NAME, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Launcher: Sheet Pilot · v${BotConfig.APP_VERSION}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    Text(
                        text = "TDLib · arm64",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFamily),
                        color = NeonCyan
                    )
                }
            }
        }

        item(key = "spacer") { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    accent: Color = NeonCyan,
    testTag: String = ""
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.5f),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            modifier = if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier,
            colors = SwitchDefaults.colors(checkedTrackColor = accent, checkedThumbColor = ObsidianBg)
        )
    }
}

@Composable
private fun SliderRow(
    label: String,
    value: Int,
    range: ClosedFloatingPointRange<Float>,
    unit: String,
    accent: Color,
    onChange: (Int) -> Unit
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            Text(
                "$value$unit",
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFamily),
                color = accent
            )
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
        )
    }
}
