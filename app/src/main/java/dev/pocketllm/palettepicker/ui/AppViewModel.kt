package dev.pocketllm.palettepicker.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.pocketllm.palettepicker.data.Crosshair
import dev.pocketllm.palettepicker.data.Palette
import dev.pocketllm.palettepicker.data.PaletteRepository
import dev.pocketllm.palettepicker.data.PaletteSample
import dev.pocketllm.palettepicker.data.PickerState
import dev.pocketllm.palettepicker.data.Screen
import dev.pocketllm.palettepicker.data.UiState
import dev.pocketllm.palettepicker.data.pixelHex
import dev.pocketllm.palettepicker.data.pickMainColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

class AppViewModel(app: Application) : AndroidViewModel(app) {

    val repository: PaletteRepository = PaletteRepository(app)

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** One-shot user-facing error, shown as a toast by MainActivity. */
    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    fun clearError() {
        _errorMessage.value = null
    }

    private val idCounter = AtomicLong(System.currentTimeMillis())
    private fun nextId(): Long = idCounter.incrementAndGet()

    init {
        val prefs = app.getSharedPreferences("lame", Context.MODE_PRIVATE)
        _state.value = _state.value.copy(darkTheme = prefs.getBoolean("dark", false))
        loadPalettes()
    }

    fun setDarkTheme(dark: Boolean) {
        _state.value = _state.value.copy(darkTheme = dark)
        getApplication<Application>()
            .getSharedPreferences("lame", Context.MODE_PRIVATE)
            .edit().putBoolean("dark", dark).apply()
    }

    private fun loadPalettes() = viewModelScope.launch {
        _state.value = _state.value.copy(loading = true)
        val list = runCatching {
            withContext(Dispatchers.IO) { repository.loadAll() }
        }.getOrDefault(emptyList())
        _state.value = _state.value.copy(palettes = list, loading = false)
    }

    fun openPalette(palette: Palette) = viewModelScope.launch {
        val bmp = runCatching {
            withContext(Dispatchers.IO) { repository.decodeImage(palette) }
        }.getOrNull()
        if (bmp == null || bmp.width <= 0 || bmp.height <= 0) {
            _errorMessage.value = "Couldn't open that saved palette."
            return@launch
        }
        val crosshairs = palette.samples.map { s -> Crosshair(nextId(), s.fx, s.fy) }
        _state.value = _state.value.copy(
            screen = Screen.Picker,
            picker = PickerState(
                paletteId = palette.id,
                name = palette.name,
                bitmap = bmp,
                crosshairs = crosshairs,
                selectedId = crosshairs.firstOrNull()?.id
            )
        )
    }

    fun backToLibrary() {
        _state.value = _state.value.copy(screen = Screen.Library)
    }

    fun onImagePicked(uri: Uri) = viewModelScope.launch {
        val bmp = runCatching {
            withContext(Dispatchers.IO) { repository.decodeFromUri(uri) }
        }.getOrNull()
        if (bmp == null || bmp.width <= 0 || bmp.height <= 0) {
            // Decode failed (revoked permission, unsupported format, …).
            // Stay put and tell the user instead of crashing.
            _errorMessage.value = "Couldn't load that image. Try another photo."
            return@launch
        }
        // A fresh image starts with exactly ONE crosshair, dead centre.
        // More are added only with the + button.
        val defaults = listOf(Crosshair(nextId(), 0.5f, 0.5f))
        // Picking an image always opens the editor, whether started
        // from the home screen or via "Replace" inside the editor.
        _state.value = _state.value.copy(
            screen = Screen.Picker,
            picker = _state.value.picker.copy(
                paletteId = null,
                bitmap = bmp,
                crosshairs = defaults,
                selectedId = defaults.first().id
            )
        )
    }

    fun updateName(value: String) = updatePicker { it.copy(name = value) }

    fun select(id: Long?) = updatePicker { it.copy(selectedId = id) }

    /** Adds a crosshair at fraction coordinates and returns its new id. */
    fun addCrosshairAt(fx: Float, fy: Float): Long {
        val id = nextId()
        updatePicker {
            it.copy(
                crosshairs = it.crosshairs + Crosshair(id, fx.coerceIn(0f, 1f), fy.coerceIn(0f, 1f)),
                selectedId = id
            )
        }
        return id
    }

    fun addCrosshair() {
        val n = _state.value.picker.crosshairs.size
        addCrosshairAt(0.2f + 0.15f * (n % 4), 0.2f + 0.15f * ((n / 4) % 4))
    }

    /** Replaces all crosshairs with the image's three main colors. */
    fun autoPick() = viewModelScope.launch {
        val bmp = _state.value.picker.bitmap ?: return@launch
        if (bmp.width <= 0 || bmp.height <= 0) return@launch
        // k-means over ~24k samples — keep it off the main thread.
        val picked = runCatching {
            withContext(Dispatchers.IO) { pickMainColors(bmp, 3) }
        }.getOrDefault(emptyList())
        if (picked.isEmpty()) return@launch
        val crosshairs = picked.map { Crosshair(nextId(), it.fx, it.fy) }
        updatePicker { it.copy(crosshairs = crosshairs, selectedId = crosshairs.firstOrNull()?.id) }
    }

    fun moveCrosshair(id: Long, fx: Float, fy: Float) {
        updatePicker {
            it.copy(
                crosshairs = it.crosshairs.map { c ->
                    if (c.id == id) c.copy(fx = fx.coerceIn(0f, 1f), fy = fy.coerceIn(0f, 1f)) else c
                }
            )
        }
    }

    fun removeSelected() {
        val picker = _state.value.picker
        val id = picker.selectedId ?: return
        val remaining = picker.crosshairs.filter { it.id != id }
        updatePicker { it.copy(crosshairs = remaining, selectedId = remaining.firstOrNull()?.id) }
    }

    fun save() = viewModelScope.launch {
        val picker = _state.value.picker
        val bmp = picker.bitmap ?: return@launch
        if (picker.crosshairs.isEmpty()) return@launch
        _state.value = _state.value.copy(picker = picker.copy(saving = true))
        val id = picker.paletteId ?: UUID.randomUUID().toString()
        val palette = Palette(
            id = id,
            name = picker.name.trim().ifBlank { "Palette" },
            createdAt = System.currentTimeMillis(),
            image = "$id.jpg",
            samples = picker.crosshairs.map { PaletteSample(it.fx, it.fy, pixelHex(bmp, it.fx, it.fy)) }
        )
        val saved = runCatching {
            withContext(Dispatchers.IO) { repository.save(palette, bmp) }
        }.isSuccess
        _state.value = _state.value.copy(picker = _state.value.picker.copy(saving = false))
        if (!saved) {
            _errorMessage.value = "Couldn't save the palette."
            return@launch
        }
        loadPalettes()
        backToLibrary()
    }

    fun deletePalette() = viewModelScope.launch {
        val id = _state.value.picker.paletteId ?: return@launch
        runCatching {
            withContext(Dispatchers.IO) { repository.delete(id) }
        }
        loadPalettes()
        backToLibrary()
    }

    private fun updatePicker(transform: (PickerState) -> PickerState) {
        _state.value = _state.value.copy(picker = transform(_state.value.picker))
    }
}
