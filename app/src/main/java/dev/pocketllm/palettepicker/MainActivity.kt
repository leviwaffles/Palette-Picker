package dev.pocketllm.palettepicker

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.pocketllm.palettepicker.data.Screen
import dev.pocketllm.palettepicker.ui.AppViewModel
import dev.pocketllm.palettepicker.ui.LibraryScreen
import dev.pocketllm.palettepicker.ui.PaletteTheme
import dev.pocketllm.palettepicker.ui.PickerScreen
import dev.pocketllm.palettepicker.ui.toast

class MainActivity : ComponentActivity() {

    private val viewModel: AppViewModel by viewModels()

    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) viewModel.onImagePicked(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            val state by viewModel.state.collectAsState()
            val error by viewModel.errorMessage.collectAsState()
            SideEffect {
                // Light bar icons on paper, dark icons on the ink background.
                val controller = WindowInsetsControllerCompat(window, window.decorView)
                controller.isAppearanceLightStatusBars = !state.darkTheme
                controller.isAppearanceLightNavigationBars = !state.darkTheme
            }
            if (error != null) {
                SideEffect {
                    toast(error!!)
                    viewModel.clearError()
                }
            }
            PaletteTheme(darkTheme = state.darkTheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = androidx.compose.material3.MaterialTheme.colorScheme.background
                ) {
                    when (state.screen) {
                        Screen.Library -> LibraryScreen(
                            palettes = state.palettes,
                            onOpenPalette = viewModel::openPalette,
                            onPickImage = { pickImageLauncher.launch("image/*") },
                            onToggleDark = { viewModel.setDarkTheme(!state.darkTheme) },
                            darkTheme = state.darkTheme
                        )
                        Screen.Picker -> PickerScreen(
                            picker = state.picker,
                            onBack = viewModel::backToLibrary,
                            onPickImage = { pickImageLauncher.launch("image/*") },
                            onNameChange = viewModel::updateName,
                            onSelect = viewModel::select,
                            onMove = viewModel::moveCrosshair,
                            onAdd = viewModel::addCrosshair,
                            onAutoPick = viewModel::autoPick,
                            onRemoveSelected = viewModel::removeSelected,
                            onSave = viewModel::save,
                            onDelete = viewModel::deletePalette
                        )
                    }
                }
            }
        }
    }
}
