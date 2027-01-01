package dev.pocketllm.palettepicker.ui

import android.content.ClipData
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.pocketllm.palettepicker.R
import dev.pocketllm.palettepicker.data.Crosshair
import dev.pocketllm.palettepicker.data.Palette
import dev.pocketllm.palettepicker.data.PaletteRepository
import dev.pocketllm.palettepicker.data.PickerState
import dev.pocketllm.palettepicker.data.pixelHex
import kotlinx.coroutines.delay

/** How long the finger must rest before the joystick appears. */
private const val JOYSTICK_HOLD_MS = 280L

/** Window bounds of the interactive controls, keyed by control id.
 *  The screen-wide gesture layer rejects touches that land inside
 *  one of these rectangles. */
private class ControlRects {
    val bounds = HashMap<String, Pair<Offset, Offset>>()
}

/** Records an interactive control's window bounds so the screen-wide
 *  gesture layer can leave it alone. */
private fun Modifier.recordControl(
    key: String,
    rects: ControlRects
): Modifier = this.then(
    Modifier.onGloballyPositioned { coordinates ->
        rects.bounds[key] = coordinates.positionInWindow() to
            Offset(coordinates.size.width.toFloat(), coordinates.size.height.toFloat())
    }
)

fun Context.toast(message: String) {
    Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}

fun Context.copyText(label: String, text: String) {
    (getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
        .setPrimaryClip(ClipData.newPlainText(label, text))
    toast("Copied $text")
}

fun hexToComposeColor(hex: String): ComposeColor {
    return try {
        ComposeColor(Color.parseColor(hex))
    } catch (e: Exception) {
        ComposeColor(0xFFE7E4DD)
    }
}

@Composable
fun LameIcon(
    icon: ImageVector,
    contentDescription: String,
    tint: ComposeColor = MaterialTheme.colorScheme.onBackground
) {
    Icon(
        imageVector = icon,
        contentDescription = contentDescription,
        tint = tint,
        modifier = Modifier.size(20.dp)
    )
}

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = tween(
            durationMillis = 120,
            easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
        ),
        label = "press"
    )
    Button(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(0.dp),
        modifier = modifier
            .graphicsLayer(scaleX = scale, scaleY = scale)
            .height(48.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun GhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    bordered: Boolean = false
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = tween(
            durationMillis = 120,
            easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
        ),
        label = "press"
    )
    Button(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(0.dp),
        modifier = modifier
            .graphicsLayer(scaleX = scale, scaleY = scale)
            .height(48.dp)
            .let { if (bordered) it.border(1.dp, MaterialTheme.colorScheme.outlineVariant) else it },
        colors = ButtonDefaults.buttonColors(
            containerColor = ComposeColor.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
            disabledContainerColor = ComposeColor.Transparent,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun LibraryScreen(
    palettes: List<Palette>,
    onOpenPalette: (Palette) -> Unit,
    onPickImage: () -> Unit,
    onToggleDark: () -> Unit,
    darkTheme: Boolean
) {
    val context = LocalContext.current
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 24.dp)
    ) {
        // Header — one 48dp row, clear of the status bar.
        Row(
            Modifier
                .fillMaxWidth()
                .height(48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Palette Picker", style = MaterialTheme.typography.headlineMedium)
            IconButton(
                onClick = onToggleDark,
                modifier = Modifier.size(48.dp)
            ) {
                LameIcon(
                    icon = ImageVector.vectorResource(R.drawable.ic_dark_mode),
                    contentDescription = "Toggle dark theme",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "One image. A set of colors.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(24.dp))

        // The image-choosing action lives here, on the first screen.
        PrimaryButton("Choose image", onClick = onPickImage, modifier = Modifier.fillMaxWidth())

        Spacer(Modifier.height(32.dp))

        // Everything below shares the remaining space; nothing can run
        // off the bottom edge into the navigation bar.
        if (palettes.isEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                Text("No palettes yet", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Choose an image, place crosshairs, and save the colors as a set you can return to anytime.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            Text(
                "Saved palettes",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
            LazyColumn(
                Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(32.dp)
            ) {
                items(palettes) { palette ->
                    PaletteGroup(
                        palette = palette,
                        onClick = { onOpenPalette(palette) },
                        onCopy = { hex -> context.copyText("color", hex) }
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun PaletteGroup(
    palette: Palette,
    onClick: () -> Unit,
    onCopy: (String) -> Unit
) {
    val context = LocalContext.current
    val thumbnail: Bitmap? = remember(palette.id, palette.image) {
        try {
            PaletteRepository(context).thumbnail(palette)
        } catch (e: Exception) {
            null
        }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (thumbnail != null && thumbnail.width > 0 && thumbnail.height > 0) {
                // Aspect-preserving thumbnail, capped at 48dp — never a
                // forced square.
                val thumbScale = minOf(48f / thumbnail.width, 48f / thumbnail.height)
                Image(
                    bitmap = thumbnail.asImageBitmap(),
                    contentDescription = palette.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size((thumbnail.width * thumbScale).dp, (thumbnail.height * thumbScale).dp)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
                )
                Spacer(Modifier.size(16.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    palette.name,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${palette.samples.size} colors",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                "›",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            if (palette.samples.isEmpty()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .fillMaxHeight()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "No colors",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                palette.samples.forEach { sample ->
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .background(hexToComposeColor(sample.hex))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            .clickable { onCopy(sample.hex) }
                    )
                }
            }
        }
    }
}

@Composable
fun PickerScreen(
    picker: PickerState,
    onBack: () -> Unit,
    onPickImage: () -> Unit,
    onNameChange: (String) -> Unit,
    onSelect: (Long) -> Unit,
    onMove: (Long, Float, Float) -> Unit,
    onAdd: () -> Unit,
    onAutoPick: () -> Unit,
    onRemoveSelected: () -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val bitmap = picker.bitmap
    val hasImage = bitmap != null && bitmap.width > 0 && bitmap.height > 0

    // Image transform + joystick state. The gesture layer sits on the
    // whole screen (below), so the joystick works anywhere except on
    // the buttons themselves.
    var scale by remember(bitmap) { mutableFloatStateOf(1f) }
    var offsetX by remember(bitmap) { mutableFloatStateOf(0f) }
    var offsetY by remember(bitmap) { mutableFloatStateOf(0f) }
    var joystick by remember(bitmap) { mutableStateOf<Joystick?>(null) }
    var joyArmed by remember(bitmap) { mutableStateOf(false) }
    // Set by the gesture loop when a finger lands on empty space; the
    // LaunchedEffect below arms the joystick after a short hold.
    var joyDownPos by remember(bitmap) { mutableStateOf<Offset?>(null) }
    var joyToken by remember(bitmap) { mutableIntStateOf(0) }
    val density = LocalDensity.current

    LaunchedEffect(joyToken) {
        if (joyToken > 0) {
            delay(JOYSTICK_HOLD_MS)
            val pos = joyDownPos
            if (pos != null) {
                joyArmed = true
                joystick = Joystick(pos, pos)
            }
        }
    }

    // Window bounds of every interactive control, so the joystick
    // layer never starts on a button, the name field, or a swatch.
    val controlRects = remember { ControlRects() }

    // Live views for the gesture lambda without restarting it on every move.
    val crosshairRef = remember { mutableStateOf(picker.crosshairs) }
    crosshairRef.value = picker.crosshairs
    val selectedRef = remember { mutableStateOf(picker.selectedId) }
    selectedRef.value = picker.selectedId

    // Where the canvas band sits, relative to the outer Box that owns
    // the gesture layer. Both are measured in window coordinates and
    // subtracted, which cancels out the status-bar padding offset.
    var outerWindowPos by remember { mutableStateOf(Offset.Zero) }
    var canvasWindowPos by remember(bitmap) { mutableStateOf(Offset.Zero) }
    var canvasSize by remember(bitmap) { mutableStateOf(Offset.Zero) }

    // Joystick overlay colors, read in the composable context.
    val joyHalo = MaterialTheme.colorScheme.background
    val joyFog = MaterialTheme.colorScheme.outlineVariant
    val joyInk = MaterialTheme.colorScheme.onBackground

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete palette?") },
            text = { Text("This removes the image and its colors.") },
            confirmButton = {
                TextButton(onClick = { showDeleteConfirm = false; onDelete() }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }

    Box(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .onGloballyPositioned { outerWindowPos = it.positionInWindow() }
            // Screen-wide joystick layer. Touches that land on a
            // recorded control are rejected up front, so the joystick
            // only fires on everything else — header, readout, gaps.
            .pointerInput(bitmap) {
                val bmp = bitmap ?: return@pointerInput
                if (bmp.width <= 0 || bmp.height <= 0) return@pointerInput
                awaitEachGesture {
                    val downEvent = awaitPointerEvent()
                    val first = downEvent.changes.firstOrNull { it.pressed && !it.previousPressed }
                        ?: return@awaitEachGesture
                    if (canvasSize.x <= 0f || canvasSize.y <= 0f) return@awaitEachGesture

                    // Never start the joystick on an interactive control.
                    val windowPoint = first.position + outerWindowPos
                    val pad = 4f * density.density
                    val blocked = controlRects.bounds.values.any { (pos, size) ->
                        windowPoint.x >= pos.x - pad && windowPoint.x <= pos.x + size.x + pad &&
                            windowPoint.y >= pos.y - pad && windowPoint.y <= pos.y + size.y + pad
                    }
                    if (blocked) return@awaitEachGesture

                    val w = canvasSize.x
                    val h = canvasSize.y
                    val canvasOffset = canvasWindowPos - outerWindowPos
                    val local = first.position - canvasOffset

                    fun hitAt(pos: Offset): Crosshair? {
                        val hitRadius = 28f * density.density
                        return crosshairRef.value.firstOrNull { c ->
                            val p = toScreenCoords(
                                bmp, c.fx, c.fy, w, h, scale, offsetX, offsetY
                            )
                            val dx = pos.x - p.x
                            val dy = pos.y - p.y
                            dx * dx + dy * dy <= hitRadius * hitRadius
                        }
                    }

                    fun applyTransform(centroid: Offset, pan: Offset, zoom: Float) {
                        val base = baseScaleFor(bmp, w, h)
                        if (base <= 0f) return
                        val oldTotal = base * scale
                        if (oldTotal <= 0f || oldTotal.isNaN()) return
                        val newScale = (scale * zoom).coerceIn(1f, 6f)
                        val newTotal = base * newScale
                        val imgX = (centroid.x -
                            ((w - bmp.width * oldTotal) / 2f + offsetX)) / oldTotal
                        val imgY = (centroid.y -
                            ((h - bmp.height * oldTotal) / 2f + offsetY)) / oldTotal
                        offsetX = centroid.x - imgX * newTotal -
                            (w - bmp.width * newTotal) / 2f
                        offsetY = centroid.y - imgY * newTotal -
                            (h - bmp.height * newTotal) / 2f
                        offsetX += pan.x
                        offsetY += pan.y
                        scale = newScale
                        val maxX = ((bmp.width * newTotal - w) / 2f).coerceAtLeast(0f)
                        val maxY = ((bmp.height * newTotal - h) / 2f).coerceAtLeast(0f)
                        offsetX = offsetX.coerceIn(-maxX, maxX)
                        offsetY = offsetY.coerceIn(-maxY, maxY)
                    }

                    val hit = hitAt(local)
                    if (hit != null) {
                        // Grabbed a crosshair: drag it directly, immediately.
                        onSelect(hit.id)
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.filter { it.pressed }.size >= 2) {
                                // Pinch / pan.
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    if (ev.changes.all { !it.pressed }) break
                                    applyTransform(
                                        ev.calculateCentroid() - canvasOffset,
                                        ev.calculatePan(),
                                        ev.calculateZoom()
                                    )
                                    ev.changes.forEach { it.consume() }
                                }
                                break
                            }
                            val change = event.changes.firstOrNull { it.id == first.id } ?: continue
                            if (!change.pressed) break
                            val img = toImageCoords(
                                bmp, change.position - canvasOffset, w, h,
                                scale, offsetX, offsetY
                            )
                            onMove(
                                hit.id,
                                (img.x / bmp.width).coerceIn(0f, 1f),
                                (img.y / bmp.height).coerceIn(0f, 1f)
                            )
                            change.consume()
                        }
                        return@awaitEachGesture
                    }

                    // Empty space: the joystick arms after a short hold
                    // (LaunchedEffect on joyToken). Until then, moving
                    // or lifting cancels it.
                    joyDownPos = first.position
                    joyToken++
                    joyArmed = false
                    var lastPos = first.position
                    var joyId: Long? = null
                    var joyFx = 0f
                    var joyFy = 0f
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.size >= 2) {
                            joyDownPos = null
                            joyArmed = false
                            joystick = null
                            // Pinch / pan.
                            while (true) {
                                val ev = awaitPointerEvent()
                                if (ev.changes.all { !it.pressed }) break
                                applyTransform(
                                    ev.calculateCentroid() - canvasOffset,
                                    ev.calculatePan(),
                                    ev.calculateZoom()
                                )
                                ev.changes.forEach { it.consume() }
                            }
                            return@awaitEachGesture
                        }
                        val change = event.changes.firstOrNull { it.id == first.id } ?: continue
                        if (!change.pressed) {
                            joyDownPos = null
                            joyArmed = false
                            joystick = null
                            return@awaitEachGesture
                        }
                        if (joyId == null && !joyArmed) {
                            if ((change.position - first.position).getDistance() > viewConfiguration.touchSlop) {
                                // Flicked before the hold elapsed.
                                joyDownPos = null
                                joyArmed = false
                                return@awaitEachGesture
                            }
                            continue
                        }
                        if (joyId == null) {
                            // Hold complete: steer the selected crosshair (or the nearest).
                            val selected =
                                crosshairRef.value.firstOrNull { it.id == selectedRef.value }
                            val nearest = crosshairRef.value.minByOrNull { c ->
                                val p = toScreenCoords(
                                    bmp, c.fx, c.fy, w, h, scale, offsetX, offsetY
                                )
                                val dx = local.x - p.x
                                val dy = local.y - p.y
                                dx * dx + dy * dy
                            }
                            val target = selected ?: nearest
                            if (target == null) {
                                joyDownPos = null
                                joyArmed = false
                                joystick = null
                                return@awaitEachGesture
                            }
                            joyId = target.id
                            joyFx = target.fx
                            joyFy = target.fy
                            onSelect(target.id)
                        }

                        val id = joyId ?: continue
                        val delta = change.position - lastPos
                        lastPos = change.position
                        val total = baseScaleFor(bmp, w, h) * scale
                        if (total > 0f && !total.isNaN() && bmp.width > 0 && bmp.height > 0) {
                            // Joystick steering: the crosshair moves in
                            // the drag direction, a touch faster than
                            // the finger.
                            joyFx = (joyFx + delta.x * 1.5f /
                                (total * bmp.width)).coerceIn(0f, 1f)
                            joyFy = (joyFy + delta.y * 1.5f /
                                (total * bmp.height)).coerceIn(0f, 1f)
                            onMove(id, joyFx, joyFy)
                        }
                        // Knob follows the finger, clamped to the stick radius.
                        val radius = 56f * density.density
                        val raw = change.position - first.position
                        val dist = raw.getDistance()
                        val knobOffset = if (dist > radius) raw * (radius / dist) else raw
                        joystick = Joystick(first.position, first.position + knobOffset)
                        change.consume()
                    }
                }
            }
    ) {
        Column(Modifier.fillMaxSize()) {
            // Header — 56dp, clear of the status bar.
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(48.dp).recordControl("back", controlRects)
                ) {
                    LameIcon(
                        icon = ImageVector.vectorResource(R.drawable.ic_arrow_back),
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        "Palette",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        picker.name.ifBlank { "Untitled" },
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (picker.paletteId != null) {
                    IconButton(
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier.size(48.dp).recordControl("delete", controlRects)
                    ) {
                        LameIcon(
                            icon = ImageVector.vectorResource(R.drawable.ic_delete),
                            contentDescription = "Delete palette",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            if (!hasImage || bitmap == null) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text("No image yet", style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Go back and choose an image to start.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                // Name field
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Text(
                        "Name",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = picker.name,
                        onValueChange = onNameChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge,
                        shape = RoundedCornerShape(2.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.4f),
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface
                        ),
                        modifier = Modifier.fillMaxWidth().recordControl("name", controlRects)
                    )
                }
                Spacer(Modifier.height(16.dp))

                // Canvas takes the remaining middle space, between the
                // field above and the controls below — all inside the
                // safe area.
                Box(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 20.dp)
                        .onGloballyPositioned {
                            canvasWindowPos = it.positionInWindow()
                            canvasSize = Offset(it.size.width.toFloat(), it.size.height.toFloat())
                        }
                ) {
                    PickerCanvas(
                        bitmap = bitmap,
                        crosshairs = picker.crosshairs,
                        selectedId = picker.selectedId,
                        scale = scale,
                        offsetX = offsetX,
                        offsetY = offsetY,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Spacer(Modifier.height(16.dp))

                // Selected crosshair readout
                val selected = picker.crosshairs.firstOrNull { it.id == picker.selectedId }
                val hex = selected?.let { pixelHex(bitmap, it.fx, it.fy) }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .height(48.dp)
                        .recordControl("readout", controlRects),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (selected != null && hex != null) {
                        Box(
                            Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(hexToComposeColor(hex))
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        )
                        Spacer(Modifier.size(12.dp))
                        Text(
                            hex,
                            style = MaterialTheme.typography.bodyLarge,
                            fontFamily = FontFamily.Monospace
                        )
                        Spacer(Modifier.size(12.dp))
                        Text(
                            "tap to copy",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clickable { context.copyText("color", hex) }
                        )
                    } else {
                        Text(
                            "Drag a crosshair to move it, or use Add for another.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        "${picker.crosshairs.size} crosshair${if (picker.crosshairs.size == 1) "" else "s"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(16.dp))

                // Swatch chips
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .padding(horizontal = 20.dp)
                        .recordControl("swatches", controlRects),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (picker.crosshairs.isEmpty()) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .fillMaxHeight()
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "No crosshairs",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        picker.crosshairs.forEach { c ->
                            val h = pixelHex(bitmap, c.fx, c.fy)
                            Box(
                                Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .background(hexToComposeColor(h))
                                    .border(
                                        1.dp,
                                        if (c.id == picker.selectedId) MaterialTheme.colorScheme.error
                                        else MaterialTheme.colorScheme.outlineVariant
                                    )
                                    .clickable {
                                        onSelect(c.id)
                                        context.copyText("color", h)
                                    }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))

                // Actions: every action is a labeled, bordered 48dp button.
                // Add / − Remove, then Auto-pick / Replace,
                // then the one primary action: Save.
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .height(48.dp)
                        .recordControl("row1", controlRects),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GhostButton(
                        text = "Add",
                        onClick = onAdd,
                        bordered = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.size(8.dp))
                    GhostButton(
                        text = "− Remove",
                        onClick = onRemoveSelected,
                        enabled = picker.selectedId != null,
                        bordered = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .height(48.dp)
                        .recordControl("row2", controlRects),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GhostButton(
                        text = "Auto-pick",
                        onClick = onAutoPick,
                        bordered = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.size(8.dp))
                    GhostButton(
                        text = "Replace",
                        onClick = onPickImage,
                        bordered = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(12.dp))
                PrimaryButton(
                    text = if (picker.saving) "Saving…" else "Save",
                    onClick = onSave,
                    enabled = picker.crosshairs.isNotEmpty() && !picker.saving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .recordControl("save", controlRects)
                )
                Spacer(Modifier.height(24.dp))
            }
        }

        // Joystick overlay — drawn above everything, pointer-transparent.
        // It only appears once the finger has held still for the hold time.
        if (joystick != null && hasImage) {
            Canvas(Modifier.fillMaxSize()) {
                drawJoystick(joystick!!, density, joyHalo, joyFog, joyInk)
            }
        }
    }
}
