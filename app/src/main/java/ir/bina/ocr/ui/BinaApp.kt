package ir.bina.ocr.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import ir.bina.ocr.MainViewModel
import ir.bina.ocr.model.Screen

@Composable
fun BinaApp(vm: MainViewModel = viewModel()) {
    val snackbarHostState = remember { SnackbarHostState() }
    val message = vm.message

    LaunchedEffect(message) {
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            vm.clearMessage()
        }
    }

    BackHandler(enabled = vm.screen != Screen.Home) { vm.back() }

    Box(modifier = Modifier.fillMaxSize()) {
        Crossfade(targetState = vm.screen, label = "screen") { screen ->
            when (screen) {
                Screen.Home -> HomeScreen(vm)
                Screen.Processing -> ProcessingScreen(vm)
                Screen.Editor -> EditorScreen(vm)
                Screen.Settings -> SettingsScreen(vm)
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(16.dp),
        )
    }
}
