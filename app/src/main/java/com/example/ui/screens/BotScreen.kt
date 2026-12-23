package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.BotProfile
import com.example.ui.MainViewModel
import com.example.ui.components.AppIcons
import com.example.ui.components.SectionCard
import com.example.ui.components.StatusBanner
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.MonoFamily
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.RoseError
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateSurfaceHigh
import com.example.ui.theme.TextSecondary

@Composable
fun BotScreen(viewModel: MainViewModel) {
    val bots by viewModel.bots.collectAsStateWithLifecycle()
    val activeBotId by viewModel.activeBotId.collectAsStateWithLifecycle()
    val botStatus by viewModel.botStatus.collectAsStateWithLifecycle()

    val activeBot = bots.firstOrNull { it.id == activeBotId } ?: bots.first()
    var editingBot by remember { mutableStateOf<BotProfile?>(null) }
    var isNewBot by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 640.dp),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "Bot & Commands",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "Select your Telegram bot, edit the command sequence, and configure stop/done commands.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }

        // Bot selector row
        item {
            SectionCard(
                title = "Select Bot",
                icon = AppIcons.Bot,
                accent = NeonCyan,
                trailing = {
                    TextButton(
                        onClick = {
                            isNewBot = true
                            editingBot = BotProfile(name = "Bot ${bots.size + 1}")
                        },
                        modifier = Modifier.testTag("add_bot_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("New Bot")
                    }
                }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    bots.forEach { bot ->
                        val selected = bot.id == activeBot.id
                        FilterChip(
                            selected = selected,
                            onClick = { viewModel.selectBot(bot.id) },
                            label = { Text(bot.name) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = NeonCyan.copy(alpha = 0.2f),
                                selectedLabelColor = NeonCyan
                            )
                        )
                    }
                }

                // Active bot details summary
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = SlateSurfaceHigh,
                    border = BorderStroke(1.dp, SlateBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activeBot.name,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = if (activeBot.token.isBlank()) "Token not set" else "Token: ••••${activeBot.token.takeLast(6)}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                                    color = TextSecondary
                                )
                                Text(
                                    text = if (activeBot.chatId.isBlank()) "Chat ID not set" else "Chat ID: ${activeBot.chatId}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                                    color = TextSecondary
                                )
                            }
                            IconButton(
                                onClick = {
                                    isNewBot = false
                                    editingBot = activeBot
                                },
                                modifier = Modifier.testTag("edit_bot_button")
                            ) {
                                Icon(Icons.Filled.Edit, contentDescription = "Edit bot", tint = NeonCyan)
                            }
                            if (bots.size > 1) {
                                IconButton(
                                    onClick = { viewModel.deleteBot(activeBot.id) },
                                    modifier = Modifier.testTag("delete_bot_button")
                                ) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Delete bot", tint = RoseError)
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { viewModel.testActiveBot() },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("test_bot_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NeonCyan,
                            contentColor = ObsidianBg
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Test Bot")
                    }
                    OutlinedButton(
                        onClick = { viewModel.detectChatId() },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("detect_chat_id_button"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SlateBorder)
                    ) {
                        Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Find Chat ID")
                    }
                }

                StatusBanner(botStatus)
            }
        }

        // Dynamic Commands List (starts with ONE field + "+ Add command")
        item {
            SectionCard(
                title = "Command Sequence",
                subtitle = "Sent one after another on 👥 (waits for bot reply between each)",
                icon = AppIcons.CodeBlock,
                accent = ElectricViolet
            ) {
                val commands = activeBot.commands.ifEmpty { listOf("") }
                commands.forEachIndexed { index, cmd ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        OutlinedTextField(
                            value = cmd,
                            onValueChange = { updated ->
                                viewModel.updateActiveBot { bot ->
                                    val mutable = bot.commands.ifEmpty { listOf("") }.toMutableList()
                                    if (index in mutable.indices) mutable[index] = updated
                                    bot.copy(commands = mutable)
                                }
                            },
                            label = { Text("Command ${index + 1}") },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFamily),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("command_input_$index"),
                            shape = RoundedCornerShape(12.dp)
                        )
                        Column {
                            IconButton(
                                onClick = {
                                    if (index > 0) {
                                        viewModel.updateActiveBot { bot ->
                                            val mutable = bot.commands.toMutableList()
                                            val item = mutable.removeAt(index)
                                            mutable.add(index - 1, item)
                                            bot.copy(commands = mutable)
                                        }
                                    }
                                },
                                enabled = index > 0
                            ) {
                                Icon(
                                    Icons.Filled.KeyboardArrowUp,
                                    contentDescription = "Move command up",
                                    tint = if (index > 0) NeonCyan else TextSecondary.copy(alpha = 0.3f)
                                )
                            }
                            IconButton(
                                onClick = {
                                    if (index < commands.lastIndex) {
                                        viewModel.updateActiveBot { bot ->
                                            val mutable = bot.commands.toMutableList()
                                            val item = mutable.removeAt(index)
                                            mutable.add(index + 1, item)
                                            bot.copy(commands = mutable)
                                        }
                                    }
                                },
                                enabled = index < commands.lastIndex
                            ) {
                                Icon(
                                    Icons.Filled.KeyboardArrowDown,
                                    contentDescription = "Move command down",
                                    tint = if (index < commands.lastIndex) NeonCyan else TextSecondary.copy(alpha = 0.3f)
                                )
                            }
                        }
                        if (commands.size > 1) {
                            IconButton(
                                onClick = {
                                    viewModel.updateActiveBot { bot ->
                                        val mutable = bot.commands.toMutableList()
                                        mutable.removeAt(index)
                                        bot.copy(commands = if (mutable.isEmpty()) listOf("") else mutable)
                                    }
                                }
                            ) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = "Remove command",
                                    tint = RoseError
                                )
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = {
                        viewModel.updateActiveBot { bot ->
                            bot.copy(commands = bot.commands.ifEmpty { listOf("") } + "")
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("add_command_button"),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, ElectricViolet.copy(alpha = 0.5f))
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add command")
                }
            }
        }

        // Break Command (❎) & Last Command (✅)
        item {
            SectionCard(
                title = "Status Commands",
                subtitle = "Sent automatically when closing a row",
                icon = AppIcons.Bolt,
                accent = NeonCyan
            ) {
                OutlinedTextField(
                    value = activeBot.breakCommand,
                    onValueChange = { text ->
                        viewModel.updateActiveBot { it.copy(breakCommand = text) }
                    },
                    label = { Text("Break name / Break command (sent by ❎)") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFamily),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("break_command_input"),
                    shape = RoundedCornerShape(12.dp)
                )
                OutlinedTextField(
                    value = activeBot.lastCommand,
                    onValueChange = { text ->
                        viewModel.updateActiveBot { it.copy(lastCommand = text) }
                    },
                    label = { Text("Last command (sent by ✅)") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFamily),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("last_command_input"),
                    shape = RoundedCornerShape(12.dp)
                )
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }

    editingBot?.let { draft ->
        BotEditDialog(
            initial = draft,
            isNew = isNewBot,
            onDismiss = { editingBot = null },
            onSave = { updated ->
                viewModel.upsertBot(updated, selectImmediately = true)
                editingBot = null
            }
        )
    }
}

@Composable
private fun BotEditDialog(
    initial: BotProfile,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (BotProfile) -> Unit
) {
    var name by remember(initial.id) { mutableStateOf(initial.name) }
    var token by remember(initial.id) { mutableStateOf(initial.token) }
    var chatId by remember(initial.id) { mutableStateOf(initial.chatId) }
    var showToken by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SlateSurfaceHigh,
        title = { Text(if (isNew) "Add Telegram Bot" else "Edit Telegram Bot") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Bot Display Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it.trim() },
                    label = { Text("Bot Token (from @BotFather)") },
                    singleLine = true,
                    visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                    trailingIcon = {
                        IconButton(onClick = { showToken = !showToken }) {
                            Icon(
                                imageVector = if (showToken) AppIcons.EyeOff else AppIcons.EyeOn,
                                contentDescription = if (showToken) "Hide token" else "Show token"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = chatId,
                    onValueChange = { chatId = it.trim() },
                    label = { Text("Chat ID (or tap Find Chat ID)") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        initial.copy(
                            name = name.trim().ifBlank { "My Bot" },
                            token = token.trim(),
                            chatId = chatId.trim()
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = ObsidianBg)
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
