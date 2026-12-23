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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.LogEntry
import com.example.core.LogType
import com.example.ui.MainViewModel
import com.example.ui.components.AppIcons
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.ElectricVioletContainer
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldOk
import com.example.ui.theme.MonoFamily
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.NeonCyanContainer
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.RoseContainer
import com.example.ui.theme.RoseError
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SlateSurfaceHigh
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Chat-style chronological log:
 *   OLDEST at TOP, NEWEST at BOTTOM.
 * - Sent commands: RIGHT aligned
 * - Bot replies: LEFT aligned
 * - Sheet writes / info / warnings / errors: centered small coloured system lines
 * Tap any item to copy its text.
 */
@Composable
fun LogScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var showClearDialog by remember { mutableStateOf(false) }

    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    // Ensure chronological order: oldest index 0 (TOP), newest last index (BOTTOM)
    val orderedLogs = remember(logs) { logs.sortedBy { it.timestampMs } }

    val isAtBottom by remember {
        derivedStateOf {
            val layout = listState.layoutInfo
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            layout.totalItemsCount == 0 || lastVisible >= layout.totalItemsCount - 2
        }
    }

    LaunchedEffect(orderedLogs.size) {
        if (orderedLogs.isNotEmpty() && isAtBottom) {
            listState.animateScrollToItem(orderedLogs.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 640.dp)
    ) {
        // Header with Clear & Export
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Activity Log",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Oldest at top · newest at bottom · tap any line to copy",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            IconButton(
                onClick = { viewModel.exportLogs(context) },
                modifier = Modifier.testTag("export_log_button")
            ) {
                Icon(Icons.Filled.Share, contentDescription = "Export log", tint = NeonCyan)
            }
            IconButton(
                onClick = { showClearDialog = true },
                modifier = Modifier.testTag("clear_log_button")
            ) {
                Icon(Icons.Filled.Delete, contentDescription = "Clear log", tint = RoseError)
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (orderedLogs.isEmpty()) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = SlateSurface,
                        border = BorderStroke(1.dp, SlateBorder)
                    ) {
                        Icon(
                            imageVector = AppIcons.ChatLog,
                            contentDescription = null,
                            tint = NeonCyan,
                            modifier = Modifier
                                .padding(18.dp)
                                .size(34.dp)
                        )
                    }
                    Text(
                        text = "No activity yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = "Start Floating or test your Bot/Sheet. Commands appear on the right, bot replies on the left, and sheet writes in the center.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("log_list"),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(orderedLogs, key = { it.id }) { entry ->
                        LogItemRow(
                            entry = entry,
                            timeText = timeFmt.format(Date(entry.timestampMs)),
                            onTap = { viewModel.copyText("Log", entry.text) }
                        )
                    }
                    item { Spacer(Modifier.height(12.dp)) }
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = orderedLogs.isNotEmpty() && !isAtBottom,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
            ) {
                SmallFloatingActionButton(
                    onClick = {
                        scope.launch {
                            listState.animateScrollToItem(orderedLogs.lastIndex)
                        }
                    },
                    containerColor = NeonCyan,
                    contentColor = ObsidianBg
                ) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Jump to latest")
                }
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            containerColor = SlateSurfaceHigh,
            title = { Text("Clear Log?") },
            text = { Text("This removes all saved chat and system log lines from this device.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearLogs()
                        showClearDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RoseError, contentColor = ObsidianBg)
                ) {
                    Text("Clear")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun LogItemRow(
    entry: LogEntry,
    timeText: String,
    onTap: () -> Unit
) {
    when (entry.type) {
        LogType.COMMAND -> {
            // Sent command on the RIGHT
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Surface(
                    modifier = Modifier
                        .widthIn(max = 290.dp)
                        .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 4.dp, bottomStart = 14.dp, bottomEnd = 14.dp))
                        .clickable(onClick = onTap),
                    color = NeonCyanContainer,
                    border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.45f))
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(
                            text = entry.text,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                            color = TextPrimary
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "You · $timeText",
                            style = MaterialTheme.typography.labelSmall,
                            color = NeonCyan.copy(alpha = 0.8f),
                            modifier = Modifier.align(Alignment.End)
                        )
                    }
                }
            }
        }

        LogType.BOT_REPLY -> {
            // Bot reply on the LEFT
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Start
            ) {
                Surface(
                    modifier = Modifier
                        .widthIn(max = 300.dp)
                        .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 14.dp, bottomStart = 14.dp, bottomEnd = 14.dp))
                        .clickable(onClick = onTap),
                    color = ElectricVioletContainer,
                    border = BorderStroke(1.dp, SlateBorder)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(
                            text = entry.text,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                            color = TextPrimary
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "Bot · $timeText",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }
            }
        }

        LogType.SHEET_WRITE, LogType.INFO, LogType.WARNING, LogType.ERROR -> {
            val (bg, fg) = when (entry.type) {
                LogType.SHEET_WRITE -> EmeraldContainer to EmeraldOk
                LogType.WARNING -> AmberContainer to AmberWarn
                LogType.ERROR -> RoseContainer to RoseError
                else -> SlateSurface to TextMuted
            }
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(onClick = onTap),
                    color = bg,
                    border = BorderStroke(1.dp, fg.copy(alpha = 0.28f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = timeText,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFamily),
                            color = fg.copy(alpha = 0.75f)
                        )
                        Text(
                            text = entry.text,
                            style = MaterialTheme.typography.labelSmall,
                            color = fg
                        )
                    }
                }
            }
        }
    }
}
