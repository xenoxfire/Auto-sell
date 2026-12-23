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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.BotProfile
import com.example.core.TdAuthUiState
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
import com.example.ui.theme.RoseError
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateSurfaceHigh
import com.example.ui.theme.TextSecondary

@Composable
fun BotScreen(viewModel: MainViewModel) {
    val authState by viewModel.tdAuthState.collectAsStateWithLifecycle()
    val creds by viewModel.tdCredentials.collectAsStateWithLifecycle()
    val authFeedback by viewModel.authFeedback.collectAsStateWithLifecycle()

    val bots by viewModel.bots.collectAsStateWithLifecycle()
    val activeBotId by viewModel.activeBotId.collectAsStateWithLifecycle()
    val botStatus by viewModel.botStatus.collectAsStateWithLifecycle()

    val activeBot = bots.firstOrNull { it.id == activeBotId } ?: bots.first()

    var showLogoutDialog by remember { mutableStateOf(false) }
    var apiIdInput by remember(creds.apiId) { mutableStateOf(creds.apiId) }
    var apiHashInput by remember(creds.apiHash) { mutableStateOf(creds.apiHash) }
    var showApiHash by remember { mutableStateOf(false) }

    var phoneInput by remember { mutableStateOf("") }
    var codeInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 640.dp),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "Telegram & Bot",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "Log in with your Telegram account (TDLib) to message your boss's bot directly.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }

        // 1. Telegram Account Login (TDLib User Client)
        item {
            val isLoggedIn = authState is TdAuthUiState.Ready
            SectionCard(
                title = "Telegram Account (TDLib)",
                subtitle = when (val st = authState) {
                    is TdAuthUiState.Ready -> "Connected · session saved"
                    is TdAuthUiState.Connecting -> "Connecting to Telegram…"
                    is TdAuthUiState.WaitPhone -> "Step 2: Enter phone number"
                    is TdAuthUiState.WaitCode -> st.hint.ifBlank { "Step 3: Enter login code" }
                    is TdAuthUiState.WaitPassword -> "Step 4: Enter 2FA cloud password"
                    is TdAuthUiState.LoggingOut -> "Logging out…"
                    is TdAuthUiState.Error -> "Connection error"
                    TdAuthUiState.NeedsCredentials -> "Step 1: Enter api_id & api_hash from my.telegram.org"
                },
                icon = AppIcons.ShieldCheck,
                accent = if (isLoggedIn) EmeraldOk else NeonCyan,
                trailing = {
                    StatusBadge(
                        text = if (isLoggedIn) "ONLINE" else "LOGIN",
                        active = isLoggedIn,
                        activeColor = EmeraldOk,
                        inactiveColor = AmberWarn
                    )
                }
            ) {
                when (val st = authState) {
                    is TdAuthUiState.Ready -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = SlateSurfaceHigh,
                            border = BorderStroke(1.dp, EmeraldOk.copy(alpha = 0.35f))
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(st.displayName, style = MaterialTheme.typography.titleMedium)
                                    if (st.phoneNumber.isNotBlank()) {
                                        Text(
                                            st.phoneNumber,
                                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                                            color = TextSecondary
                                        )
                                    }
                                }
                                OutlinedButton(
                                    onClick = { showLogoutDialog = true },
                                    modifier = Modifier.testTag("logout_telegram_button"),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, RoseError.copy(alpha = 0.6f))
                                ) {
                                    Text("Log out", color = RoseError)
                                }
                            }
                        }
                    }

                    TdAuthUiState.NeedsCredentials, is TdAuthUiState.Error -> {
                        if (st is TdAuthUiState.Error) {
                            Text(st.message, style = MaterialTheme.typography.bodySmall, color = RoseError)
                        }
                        OutlinedTextField(
                            value = apiIdInput,
                            onValueChange = { apiIdInput = it.filter(Char::isDigit) },
                            label = { Text("api_id (numbers only)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFamily),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("td_api_id_input"),
                            shape = RoundedCornerShape(12.dp)
                        )
                        OutlinedTextField(
                            value = apiHashInput,
                            onValueChange = { apiHashInput = it.trim() },
                            label = { Text("api_hash (from my.telegram.org)") },
                            singleLine = true,
                            visualTransformation = if (showApiHash) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showApiHash = !showApiHash }) {
                                    Icon(
                                        imageVector = if (showApiHash) AppIcons.EyeOff else AppIcons.EyeOn,
                                        contentDescription = if (showApiHash) "Hide api_hash" else "Show api_hash"
                                    )
                                }
                            },
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFamily),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("td_api_hash_input"),
                            shape = RoundedCornerShape(12.dp)
                        )
                        Button(
                            onClick = { viewModel.saveAndStartTdLib(apiIdInput, apiHashInput) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("td_connect_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = ObsidianBg),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Continue to Login")
                        }
                    }

                    TdAuthUiState.Connecting, TdAuthUiState.LoggingOut -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(vertical = 8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = NeonCyan)
                            Text(
                                text = if (st is TdAuthUiState.LoggingOut) "Signing out & clearing session…" else "Initializing TDLib session…",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }

                    TdAuthUiState.WaitPhone -> {
                        OutlinedTextField(
                            value = phoneInput,
                            onValueChange = { phoneInput = it },
                            label = { Text("Phone number (with country code)") },
                            placeholder = { Text("+8801XXXXXXXXX") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFamily),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("td_phone_input"),
                            shape = RoundedCornerShape(12.dp)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { viewModel.submitPhone(phoneInput) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("td_send_code_button"),
                                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = ObsidianBg),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Send Login Code")
                            }
                            TextButton(onClick = { viewModel.logoutTelegram() }) {
                                Text("Reset Keys")
                            }
                        }
                    }

                    is TdAuthUiState.WaitCode -> {
                        OutlinedTextField(
                            value = codeInput,
                            onValueChange = { codeInput = it.filter(Char::isDigit) },
                            label = { Text("Login Code (from Telegram / SMS)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFamily),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("td_code_input"),
                            shape = RoundedCornerShape(12.dp)
                        )
                        Button(
                            onClick = { viewModel.submitCode(codeInput) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("td_verify_code_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = ObsidianBg),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Verify Code")
                        }
                    }

                    is TdAuthUiState.WaitPassword -> {
                        if (st.hint.isNotBlank()) {
                            Text("Hint: ${st.hint}", style = MaterialTheme.typography.bodySmall, color = AmberWarn)
                        }
                        OutlinedTextField(
                            value = passwordInput,
                            onValueChange = { passwordInput = it },
                            label = { Text("2FA Cloud Password") },
                            singleLine = true,
                            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showPassword = !showPassword }) {
                                    Icon(
                                        imageVector = if (showPassword) AppIcons.EyeOff else AppIcons.EyeOn,
                                        contentDescription = if (showPassword) "Hide password" else "Show password"
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("td_password_input"),
                            shape = RoundedCornerShape(12.dp)
                        )
                        Button(
                            onClick = { viewModel.submitPassword(passwordInput) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("td_verify_password_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = ObsidianBg),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Sign In")
                        }
                    }
                }

                StatusBanner(authFeedback)
            }
        }

        // 2. Boss's Bot Link Resolution (single-chat strict isolation)
        item {
            SectionCard(
                title = "Target Work Bot Link",
                subtitle = "Only this chat is read & written. All other Telegram chats are ignored.",
                icon = AppIcons.Bot,
                accent = ElectricViolet,
                trailing = {
                    TextButton(
                        onClick = {
                            val newBot = BotProfile(name = "Preset ${bots.size + 1}")
                            viewModel.upsertBot(newBot, selectImmediately = true)
                        },
                        modifier = Modifier.testTag("add_bot_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Preset")
                    }
                }
            ) {
                if (bots.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        bots.forEach { bot ->
                            FilterChip(
                                selected = bot.id == activeBot.id,
                                onClick = { viewModel.selectBot(bot.id) },
                                label = { Text(bot.resolvedTitle.ifBlank { bot.name }) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ElectricViolet.copy(alpha = 0.22f),
                                    selectedLabelColor = NeonCyan
                                )
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = activeBot.botLink,
                    onValueChange = { link ->
                        viewModel.updateActiveBot { it.copy(botLink = link) }
                    },
                    label = { Text("Bot Link (e.g. t.me/botname or @botname)") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFamily),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("bot_link_input"),
                    shape = RoundedCornerShape(12.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { viewModel.resolveActiveBotLink() },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("resolve_bot_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet, contentColor = MaterialTheme.colorScheme.onBackground),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Resolve & Open Chat")
                    }
                    if (bots.size > 1) {
                        IconButton(onClick = { viewModel.deleteBot(activeBot.id) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete preset", tint = RoseError)
                        }
                    }
                }

                if (activeBot.resolvedChatId != 0L) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = SlateSurfaceHigh,
                        border = BorderStroke(1.dp, EmeraldOk.copy(alpha = 0.4f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Check, contentDescription = null, tint = EmeraldOk, modifier = Modifier.size(16.dp))
                            Column {
                                Text(
                                    text = activeBot.resolvedTitle.ifBlank { "@${activeBot.resolvedUsername}" },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = EmeraldOk
                                )
                                Text(
                                    text = "@${activeBot.resolvedUsername} · Chat ID: ${activeBot.resolvedChatId}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }

                StatusBanner(botStatus)
            }
        }

        // 3. Dynamic Commands List (starts with ONE field + "+ Add command")
        item {
            SectionCard(
                title = "Command Sequence",
                subtitle = "Sent one after another on 👥 (waits for bot reply between each)",
                icon = AppIcons.CodeBlock,
                accent = NeonCyan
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
                                Icon(Icons.Filled.Delete, contentDescription = "Delete command", tint = RoseError)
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
                    border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.5f))
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add command")
                }
            }
        }

        // 4. Break command (❎) & Last command (✅)
        item {
            SectionCard(
                title = "Status Commands",
                subtitle = "Sent automatically when closing a row",
                icon = AppIcons.Bolt,
                accent = ElectricViolet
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

    if (showLogoutDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutDialog = false },
            containerColor = SlateSurfaceHigh,
            title = { Text("Log out of Telegram?") },
            text = { Text("Your saved TDLib session on this phone will be removed. You will need to enter your phone number and code again to reconnect.") },
            confirmButton = {
                Button(
                    onClick = {
                        showLogoutDialog = false
                        viewModel.logoutTelegram()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RoseError, contentColor = ObsidianBg)
                ) {
                    Text("Log out")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutDialog = false }) { Text("Cancel") }
            }
        )
    }
}
