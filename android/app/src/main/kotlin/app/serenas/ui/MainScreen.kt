package app.serenas.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import java.time.LocalDate

sealed interface Screen {
    data object Home : Screen
    data class Day(val date: LocalDate) : Screen
    data object Settings : Screen
}

@Composable
fun MainScreen(ui: UiState, actions: Actions) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) {
            if (ui.screen != Screen.Home) BackHandler(onBack = actions::back)
            when (val screen = ui.screen) {
                Screen.Home -> HomeScreen(ui, actions)
                Screen.Settings -> SettingsScreen(ui, actions)
                is Screen.Day -> {
                    val snapshot = ui.snapshot
                    val stored = snapshot?.days?.firstOrNull { it.report.date == screen.date }
                    val day = stored?.report ?: snapshot?.result?.days?.firstOrNull { it.date == screen.date }
                    if (snapshot != null && day != null) DayScreen(day, snapshot, actions)
                    else LaunchedEffect(Unit) { actions.back() }
                }
            }
        }
    }
}
