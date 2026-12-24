package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.AppTab
import com.example.ui.MainViewModel
import com.example.ui.components.AppIcons
import com.example.ui.screens.BotScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LogScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SheetScreen
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.NeonCyanContainer
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SheetPilotTheme
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SlateSurfaceHigh
import com.example.ui.theme.TextSecondary

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            SheetPilotTheme {
                SheetPilotRoot(viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun SheetPilotRoot(viewModel: MainViewModel) {
    var currentTab by rememberSaveable { mutableStateOf(AppTab.HOME) }
    // Keep visited tab compositions alive for zero-lag instant switching (no animations, no re-creation)
    val visitedTabs = remember { mutableStateListOf(AppTab.HOME) }
    if (currentTab !in visitedTabs) {
        visitedTabs.add(currentTab)
    }

    if (currentTab != AppTab.HOME) {
        BackHandler { currentTab = AppTab.HOME }
    }

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            NavigationBar(
                containerColor = SlateSurface,
                contentColor = TextSecondary,
                modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
            ) {
                AppTab.entries.forEach { tab ->
                    val selected = currentTab == tab
                    val icon = when (tab) {
                        AppTab.HOME -> Icons.Filled.Home
                        AppTab.BOT -> AppIcons.Bot
                        AppTab.SHEET -> AppIcons.SheetGrid
                        AppTab.LOG -> AppIcons.ChatLog
                        AppTab.SETTINGS -> Icons.Filled.Settings
                    }
                    NavigationBarItem(
                        selected = selected,
                        onClick = { currentTab = tab },
                        icon = {
                            Icon(
                                imageVector = icon,
                                contentDescription = tab.label,
                                modifier = Modifier.size(22.dp)
                            )
                        },
                        label = { Text(tab.label) },
                        modifier = Modifier.testTag("nav_${tab.name.lowercase()}"),
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = NeonCyan,
                            selectedTextColor = NeonCyan,
                            indicatorColor = NeonCyanContainer,
                            unselectedIconColor = TextSecondary,
                            unselectedTextColor = TextSecondary
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            AppTab.entries.forEach { tab ->
                if (tab in visitedTabs) {
                    val isSelected = currentTab == tab
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .keepAliveVisibility(isSelected),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        when (tab) {
                            AppTab.HOME -> HomeScreen(
                                viewModel = viewModel,
                                onOpenSheetTab = { currentTab = AppTab.SHEET }
                            )
                            AppTab.BOT -> BotScreen(viewModel)
                            AppTab.SHEET -> SheetScreen(viewModel)
                            AppTab.LOG -> LogScreen(viewModel)
                            AppTab.SETTINGS -> SettingsScreen(viewModel)
                        }
                    }
                }
            }
        }
    }

    // Scoped confirm dialog collector so only the dialog recomposes when triggered
    Confirm2faDialogHost(viewModel)
}

@Composable
private fun Confirm2faDialogHost(viewModel: MainViewModel) {
    val pendingConfirmSecret by viewModel.pendingConfirm2faSecret.collectAsStateWithLifecycle()
    pendingConfirmSecret?.let { secret ->
        val masked = if (secret.length > 8) "${secret.take(4)}••••${secret.takeLast(4)}" else "••••"
        AlertDialog(
            onDismissRequest = { viewModel.dismissSend2fa() },
            containerColor = SlateSurfaceHigh,
            title = { Text("🔒 Send 2FA Secret to Bot?") },
            text = { Text("Secret ($masked) is already copied to clipboard. Send it to your bot now?") },
            confirmButton = {
                Button(
                    onClick = { viewModel.confirmSend2fa() },
                    colors = ButtonDefaults.buttonColors(containerColor = AmberWarn, contentColor = Color.Black)
                ) {
                    Text("Send")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissSend2fa() }) { Text("Cancel") }
            }
        )
    }
}

/**
 * Keeps a tab composable alive in memory while hiding inactive tabs with zero layout size
 * and zero touch interception, making tab switches instantaneous.
 */
private fun Modifier.keepAliveVisibility(visible: Boolean): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    if (visible) {
        layout(placeable.width, placeable.height) {
            placeable.place(0, 0)
        }
    } else {
        layout(0, 0) { }
    }
}
