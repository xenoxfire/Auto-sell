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
        item {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "Configure reply chips, floating bubble style, 2FA behavior, and safety timeouts.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }

        // Show Keys List (Bot Replies -> Chips)
        item {
            SectionCard(
                title = "Show Keys (Reply Chips)",
                subtitle = "Only monospace values for these keys appear beside bubbles. \"${BotConfig.SECOND_NAME_LABEL}\" is shown as \"${BotConfig.SECOND_NAME_UI_LABEL}\".",
                icon = AppIcons.CodeBlock,
                accent = NeonCyan,
                trailing = {
                    TextButton(onClick = {
                        viewModel.updateSettings(settings.copy(showKeys = BotConfig.DEFAULT_SHOW_KEYS))
                    }) {
                        Text("Reset")
                    }
                }
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    settings.showKeys.forEach { key ->
                        val uiLabel = BotConfig.displayLabelFor(key)
                        val chipText = if (uiLabel != key) "$key → $uiLabel" else key
                        InputChip(
                            selected = true,
                            onClick = {
                                viewModel.updateSettings(
                                    settings.copy(showKeys = settings.showKeys.filterNot { it == key })
                                )
                            },
                            label = {
                                Text(
                                    text = chipText,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFamily)
                                )
                            },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Remove $key",
                                    modifier = Modifier.size(16.dp)
                                )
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
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NeonCyan,
                            contentColor = ObsidianBg
                        )
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "Add key")
                    }
                }
            }
        }

        // Bubble Size & Opacity with Live Preview
        item {
            SectionCard(
                title = "Floating Bubbles",
                subtitle = "Changes apply instantly even while floating",
                icon = AppIcons.Layers,
                accent = ElectricViolet
            ) {
                // Live Bubble Row Preview
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = ObsidianBg,
                    border = BorderStroke(1.dp, SlateBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp)
                            .alpha(settings.bubbleOpacity),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf(
                            "☯" to NeonCyan,
                            "👥" to ElectricViolet,
                            "🔒" to AmberWarn,
                            "📨" to Color(0xFF38BDF8)
                        ).forEach { (emoji, ring) ->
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

                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Bubble Size", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${settings.bubbleSizeDp} dp",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFamily),
                            color = NeonCyan
                        )
                    }
                    Slider(
                        value = settings.bubbleSizeDp.toFloat(),
                        onValueChange = {
                            viewModel.updateSettings(settings.copy(bubbleSizeDp = it.roundToInt()))
                        },
                        valueRange = BotConfig.MIN_BUBBLE_SIZE_DP.toFloat()..BotConfig.MAX_BUBBLE_SIZE_DP.toFloat(),
                        colors = SliderDefaults.colors(thumbColor = NeonCyan, activeTrackColor = NeonCyan),
                        modifier = Modifier.testTag("bubble_size_slider")
                    )
                }

                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Bubble Opacity", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${(settings.bubbleOpacity * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFamily),
                            color = ElectricViolet
                        )
                    }
                    Slider(
                        value = settings.bubbleOpacity,
                        onValueChange = {
                            viewModel.updateSettings(settings.copy(bubbleOpacity = it))
                        },
                        valueRange = BotConfig.MIN_BUBBLE_OPACITY..BotConfig.MAX_BUBBLE_OPACITY,
                        colors = SliderDefaults.colors(thumbColor = ElectricViolet, activeTrackColor = ElectricViolet),
                        modifier = Modifier.testTag("bubble_opacity_slider")
                    )
                }
            }
        }

        // 2FA Security Option
        item {
            SectionCard(
                title = "2FA Option",
                icon = Icons.Filled.Lock,
                accent = AmberWarn
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Send 2FA secret to bot",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (settings.send2faToBot) {
                                "ON: Tapping 🔒 asks confirmation, then sends secret to bot."
                            } else {
                                "OFF (default): Tapping 🔒 copies the active row's 2FA secret to clipboard."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = settings.send2faToBot,
                        onCheckedChange = {
                            viewModel.updateSettings(settings.copy(send2faToBot = it))
                        },
                        modifier = Modifier.testTag("send_2fa_switch"),
                        colors = SwitchDefaults.colors(checkedTrackColor = AmberWarn, checkedThumbColor = ObsidianBg)
                    )
                }
            }
        }

        // Timeouts
        item {
            SectionCard(
                title = "Timeouts",
                subtitle = "Bot command chaining is event-driven; reply timeout is only a safety net",
                icon = Icons.Filled.Settings,
                accent = NeonCyan
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Bot Reply Safety Timeout", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${settings.botReplyTimeoutSec}s",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFamily),
                            color = NeonCyan
                        )
                    }
                    Slider(
                        value = settings.botReplyTimeoutSec.toFloat(),
                        onValueChange = {
                            viewModel.updateSettings(settings.copy(botReplyTimeoutSec = it.roundToInt()))
                        },
                        valueRange = 15f..120f,
                        colors = SliderDefaults.colors(thumbColor = NeonCyan, activeTrackColor = NeonCyan)
                    )
                }

                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Sheet Request Timeout", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${settings.sheetTimeoutSec}s",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFamily),
                            color = ElectricViolet
                        )
                    }
                    Slider(
                        value = settings.sheetTimeoutSec.toFloat(),
                        onValueChange = {
                            viewModel.updateSettings(settings.copy(sheetTimeoutSec = it.roundToInt()))
                        },
                        valueRange = 8f..45f,
                        colors = SliderDefaults.colors(thumbColor = ElectricViolet, activeTrackColor = ElectricViolet)
                    )
                }
            }
        }

        // About Card
        item {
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
                        text = "RFC 6238",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFamily),
                        color = NeonCyan
                    )
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}
