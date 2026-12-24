package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.AppsScriptTemplate
import com.example.core.BotConfig
import com.example.core.ColumnOverrides
import com.example.core.GoogleSheetClient
import com.example.ui.MainViewModel
import com.example.ui.components.AppIcons
import com.example.ui.components.SectionCard
import com.example.ui.components.StatusBadge
import com.example.ui.components.StatusBanner
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.EmeraldOk
import com.example.ui.theme.MonoFamily
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateSurfaceHigh
import com.example.ui.theme.TextSecondary

@Composable
fun SheetScreen(viewModel: MainViewModel) {
    val config by viewModel.sheetConfig.collectAsStateWithLifecycle()
    val snapshot by viewModel.sheetSnapshot.collectAsStateWithLifecycle()
    val status by viewModel.sheetStatus.collectAsStateWithLifecycle()
    val pendingWrites by viewModel.pendingWritesCount.collectAsStateWithLifecycle()

    var showScriptCard by remember { mutableStateOf(false) }
    val nextFreeRow = viewModel.computeNextFreeRow()
    val cols = snapshot.resolvedColumns

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 640.dp),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "Google Sheet",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "Paste your Sheet link and tap Test. No Google sign-in required.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }

        // Connection Card
        item {
            SectionCard(
                title = "Sheet Connection",
                subtitle = snapshot.sourceLabel,
                icon = AppIcons.SheetGrid,
                accent = EmeraldOk,
                trailing = {
                    if (pendingWrites > 0) {
                        StatusBadge(text = "$pendingWrites queued", active = false, inactiveColor = AmberWarn)
                    } else if (snapshot.rows.isNotEmpty()) {
                        StatusBadge(text = "${snapshot.dataRowCount} rows", active = true)
                    }
                }
            ) {
                OutlinedTextField(
                    value = config.sheetUrl,
                    onValueChange = { viewModel.updateSheetConfig(config.copy(sheetUrl = it)) },
                    label = { Text("Google Sheet Link (Anyone with the link)") },
                    placeholder = { Text("https://docs.google.com/spreadsheets/d/...") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sheet_url_input"),
                    shape = RoundedCornerShape(12.dp)
                )

                OutlinedTextField(
                    value = config.scriptUrl,
                    onValueChange = { viewModel.updateSheetConfig(config.copy(scriptUrl = it)) },
                    label = { Text("Helper Script URL (needed for writing)") },
                    placeholder = { Text("https://script.google.com/macros/s/.../exec") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("script_url_input"),
                    shape = RoundedCornerShape(12.dp)
                )

                val hasScript = GoogleSheetClient.isAppsScriptUrl(config.scriptUrl) ||
                    GoogleSheetClient.isAppsScriptUrl(config.sheetUrl)
                if (!hasScript) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = com.example.ui.theme.RoseContainer,
                        border = BorderStroke(1.dp, com.example.ui.theme.RoseError.copy(alpha = 0.55f))
                    ) {
                        Text(
                            text = "⚠ Sheet writing is OFF: paste your Apps Script /exec URL above (see 3 steps below) to save results, payloads, status, and timestamps.",
                            style = MaterialTheme.typography.bodySmall,
                            color = com.example.ui.theme.RoseError,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { viewModel.testAndRefreshSheet() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("test_sheet_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NeonCyan,
                            contentColor = ObsidianBg
                        )
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Test & Load Sheet")
                    }
                }

                StatusBanner(status)

                if (nextFreeRow != null) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = SlateSurfaceHigh,
                        border = BorderStroke(1.dp, SlateBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Next Free Row: #$nextFreeRow",
                                style = MaterialTheme.typography.titleSmall,
                                color = NeonCyan
                            )
                            val colA = snapshot.cellAt(nextFreeRow, cols.colAIndex)
                            val colB = snapshot.cellAt(nextFreeRow, cols.colBIndex)
                            Text(
                                text = "A: ${colA.ifBlank { "(empty)" }}   |   B: ${colB.ifBlank { "(empty)" }}",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                                color = TextSecondary
                            )
                        }
                    }
                }
            }
        }

        // Ready-to-Paste 3-Step Helper Script
        item {
            SectionCard(
                title = "3-Step Write Helper Script",
                subtitle = "Lets the app write to your sheet with no Google login",
                icon = AppIcons.CodeBlock,
                accent = ElectricViolet,
                trailing = {
                    IconButton(onClick = { showScriptCard = !showScriptCard }) {
                        Icon(
                            imageVector = if (showScriptCard) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                            contentDescription = if (showScriptCard) "Collapse script" else "Expand script",
                            tint = TextSecondary
                        )
                    }
                }
            ) {
                AppsScriptTemplate.SETUP_STEPS.forEachIndexed { idx, step ->
                    Text(
                        text = "${idx + 1}. $step",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.copyText("Apps Script", AppsScriptTemplate.SCRIPT_CODE) },
                        modifier = Modifier.testTag("copy_script_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ElectricViolet,
                            contentColor = MaterialTheme.colorScheme.onBackground
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(AppIcons.Copy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy Script")
                    }
                    OutlinedButton(
                        onClick = { showScriptCard = !showScriptCard },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, SlateBorder)
                    ) {
                        Text(if (showScriptCard) "Hide Code" else "Preview Code")
                    }
                }

                AnimatedVisibility(visible = showScriptCard) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = ObsidianBg,
                        border = BorderStroke(1.dp, SlateBorder)
                    ) {
                        Text(
                            text = AppsScriptTemplate.SCRIPT_CODE,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                            color = NeonCyan.copy(alpha = 0.9f),
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
        }

        // Column Mapping & Rules (Auto-detect + Manual Override)
        item {
            val ov = config.overrides
            SectionCard(
                title = "Column Mapping & 2FA Heading",
                subtitle = "Auto-detected from Row 1 headings — tap any chip to override",
                icon = AppIcons.Layers,
                accent = NeonCyan,
                trailing = {
                    if (ov != ColumnOverrides()) {
                        TextButton(onClick = {
                            viewModel.updateSheetConfig(config.copy(overrides = ColumnOverrides()))
                        }) {
                            Text("Reset Auto")
                        }
                    }
                }
            ) {
                OutlinedTextField(
                    value = config.twoFaHeader,
                    onValueChange = { viewModel.updateSheetConfig(config.copy(twoFaHeader = it)) },
                    label = { Text("2FA Column Heading Name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("twofa_header_input"),
                    shape = RoundedCornerShape(12.dp)
                )

                val totalCols = maxOf(snapshot.headers.size + 5, 10)
                ColumnOverrideRow(
                    label = "Auto-paste #1 (Col A)",
                    resolvedIndex = cols.colAIndex,
                    isManual = ov.colAIndex != null,
                    headers = snapshot.headers,
                    maxCols = totalCols,
                    onSelect = { idx -> viewModel.updateSheetConfig(config.copy(overrides = ov.copy(colAIndex = idx))) }
                )
                ColumnOverrideRow(
                    label = "Auto-paste #2 (Col B)",
                    resolvedIndex = cols.colBIndex,
                    isManual = ov.colBIndex != null,
                    headers = snapshot.headers,
                    maxCols = totalCols,
                    onSelect = { idx -> viewModel.updateSheetConfig(config.copy(overrides = ov.copy(colBIndex = idx))) }
                )
                ColumnOverrideRow(
                    label = "2FA Secret (heading \"${config.twoFaHeader}\")",
                    resolvedIndex = cols.twoFaIndex,
                    isManual = ov.twoFaIndex != null,
                    headers = snapshot.headers,
                    maxCols = totalCols,
                    onSelect = { idx -> viewModel.updateSheetConfig(config.copy(overrides = ov.copy(twoFaIndex = idx))) }
                )
                ColumnOverrideRow(
                    label = "Result (${BotConfig.SECOND_NAME_UI_LABEL})",
                    resolvedIndex = cols.resultIndex,
                    isManual = ov.resultIndex != null,
                    headers = snapshot.headers,
                    maxCols = totalCols,
                    onSelect = { idx -> viewModel.updateSheetConfig(config.copy(overrides = ov.copy(resultIndex = idx))) }
                )
                ColumnOverrideRow(
                    label = "Clipboard Text (📨)",
                    resolvedIndex = cols.payloadIndex,
                    isManual = ov.payloadIndex != null,
                    headers = snapshot.headers,
                    maxCols = totalCols,
                    onSelect = { idx -> viewModel.updateSheetConfig(config.copy(overrides = ov.copy(payloadIndex = idx))) }
                )
                ColumnOverrideRow(
                    label = "Status (✅ / ❎)",
                    resolvedIndex = cols.statusIndex,
                    isManual = ov.statusIndex != null,
                    headers = snapshot.headers,
                    maxCols = totalCols,
                    onSelect = { idx -> viewModel.updateSheetConfig(config.copy(overrides = ov.copy(statusIndex = idx))) }
                )
                ColumnOverrideRow(
                    label = "Timestamp",
                    resolvedIndex = cols.timeIndex,
                    isManual = ov.timeIndex != null,
                    headers = snapshot.headers,
                    maxCols = totalCols,
                    onSelect = { idx -> viewModel.updateSheetConfig(config.copy(overrides = ov.copy(timeIndex = idx))) }
                )
            }
        }

        // Status Texts
        item {
            SectionCard(
                title = "Status Texts",
                subtitle = "Written when closing rows and used to detect used rows",
                icon = AppIcons.ShieldCheck,
                accent = AmberWarn
            ) {
                OutlinedTextField(
                    value = config.statusCompleteText,
                    onValueChange = { viewModel.updateSheetConfig(config.copy(statusCompleteText = it)) },
                    label = { Text("Complete Status Text (✅)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
                OutlinedTextField(
                    value = config.statusCancelText,
                    onValueChange = { viewModel.updateSheetConfig(config.copy(statusCancelText = it)) },
                    label = { Text("Cancel Status Text (❎)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun ColumnOverrideRow(
    label: String,
    resolvedIndex: Int,
    isManual: Boolean,
    headers: List<String>,
    maxCols: Int,
    onSelect: (Int?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val letter = GoogleSheetClient.columnIndexToLetter(resolvedIndex)
    val headerName = if (resolvedIndex >= 0) headers.getOrNull(resolvedIndex)?.trim().orEmpty() else "Not found"
    val badgeText = if (resolvedIndex >= 0) {
        if (headerName.isNotEmpty()) "Col $letter ($headerName)" else "Col $letter"
    } else "Not found"

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Box {
            Surface(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { expanded = true },
                shape = RoundedCornerShape(8.dp),
                color = if (isManual) ElectricViolet.copy(alpha = 0.2f) else SlateSurfaceHigh,
                border = BorderStroke(
                    1.dp,
                    if (isManual) ElectricViolet.copy(alpha = 0.6f) else SlateBorder
                )
            ) {
                Text(
                    text = if (isManual) "$badgeText *" else badgeText,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFamily),
                    color = if (resolvedIndex < 0) AmberWarn else if (isManual) ElectricViolet else NeonCyan,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text("Auto-detect") },
                    onClick = {
                        onSelect(null)
                        expanded = false
                    }
                )
                for (c in 0 until maxCols) {
                    val colL = GoogleSheetClient.columnIndexToLetter(c)
                    val h = headers.getOrNull(c)?.trim().orEmpty()
                    DropdownMenuItem(
                        text = { Text(if (h.isNotEmpty()) "Col $colL — $h" else "Col $colL") },
                        onClick = {
                            onSelect(c)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}
