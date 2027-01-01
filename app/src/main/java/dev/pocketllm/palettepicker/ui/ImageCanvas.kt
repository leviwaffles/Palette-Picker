package dev.pocketllm.palettepicker.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import dev.pocketllm.palettepicker.data.Crosshair
import kotlin.math.roundToInt

/** Floating joystick shown while the user drags on empty screen space. */
internal data class Joystick(val origin: Offset, val knob: Offset)

internal fun baseScaleFor(bitmap: Bitmap, w: Float, h: Float): Float {
    if (bitmap.width <= 0 || bitmap.height <= 0 || w <= 0f || h <= 0f) return 0f
    return minOf(w / bitmap.width, h / bitmap.height)
}

/** Top-left corner of the image in canvas coordinates. */
internal fun imageOrigin(
    bitmap: Bitmap, w: Float, h: Float, scale: Float, offsetX: Float, offsetY: Float
): Offset {
    val total = baseScaleFor(bitmap, w, h) * scale
    return Offset(
        (w - bitmap.width * total) / 2f + offsetX,
        (h - bitmap.height * total) / 2f + offsetY
    )
}

/** Canvas-local point -> image pixel coordinates. */
internal fun toImageCoords(
    bitmap: Bitmap, pos: Offset, w: Float, h: Float, scale: Float, offsetX: Float, offsetY: Float
): Offset {
    val total = baseScaleFor(bitmap, w, h) * scale
    if (total <= 0f) return Offset.Zero
    val o = imageOrigin(bitmap, w, h, scale, offsetX, offsetY)
    return Offset((pos.x - o.x) / total, (pos.y - o.y) / total)
}

/** Fraction coordinates -> canvas-local point. */
internal fun toScreenCoords(
    bitmap: Bitmap, fx: Float, fy: Float, w: Float, h: Float, scale: Float, offsetX: Float, offsetY: Float
): Offset {
    val total = baseScaleFor(bitmap, w, h) * scale
    val o = imageOrigin(bitmap, w, h, scale, offsetX, offsetY)
    return Offset(fx * bitmap.width * total + o.x, fy * bitmap.height * total + o.y)
}

internal fun DrawScope.drawJoystick(
    joystick: Joystick, density: Density, halo: Color, fogLine: Color, ink: Color
) {
    val d = density.density
    val radius = 56f * d
    drawCircle(halo, radius = radius, center = joystick.origin)
    drawCircle(fogLine, radius = radius, center = joystick.origin, style = Stroke(width = 1.5f * d))
    drawCircle(ink, radius = 3f * d, center = joystick.origin)
    drawCircle(ink, radius = 22f * d, center = joystick.knob)
}

/**
 * Pure drawing of the image and its crosshairs. All gestures are handled by
 * the screen-wide layer in PickerScreen, which owns the transform state
 * passed in here.
 */
@Composable
fun PickerCanvas(
    bitmap: Bitmap,
    crosshairs: List<Crosshair>,
    selectedId: Long?,
    scale: Float,
    offsetX: Float,
    offsetY: Float,
    modifier: Modifier = Modifier
) {
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }

    // Colors must be read in the composable context, not inside the draw lambda.
    val density = LocalDensity.current
    val halo = MaterialTheme.colorScheme.background
    val ink = MaterialTheme.colorScheme.onBackground
    val signal = MaterialTheme.colorScheme.error

    Canvas(
        modifier.background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        // Never draw with a degenerate bitmap or unmeasured canvas —
        // a zero scale yields infinite/NaN geometry that crashes drawImage.
        if (bitmap.width <= 0 || bitmap.height <= 0 ||
            size.width <= 0f || size.height <= 0f ||
            scale.isNaN() || offsetX.isNaN() || offsetY.isNaN()
        ) {
            return@Canvas
        }
        val total = baseScaleFor(bitmap, size.width, size.height) * scale
        if (total <= 0f || total.isNaN() || total.isInfinite()) return@Canvas
        val o = imageOrigin(bitmap, size.width, size.height, scale, offsetX, offsetY)
        drawImage(
            image = imageBitmap,
            dstOffset = IntOffset(o.x.roundToInt(), o.y.roundToInt()),
            dstSize = IntSize(
                (bitmap.width * total).roundToInt().coerceAtLeast(1),
                (bitmap.height * total).roundToInt().coerceAtLeast(1)
            )
        )

        val d = density.density
        val tickLen = 14f * d
        val gap = 5f * d

        crosshairs.forEach { c ->
            val cx = c.fx * bitmap.width * total + o.x
            val cy = c.fy * bitmap.height * total + o.y
            val color = if (c.id == selectedId) signal else ink
            val dirs = arrayOf(-1f to 0f, 1f to 0f, 0f to -1f, 0f to 1f)
            for ((dx, dy) in dirs) {
                val from = Offset(cx + dx * gap, cy + dy * gap)
                val to = Offset(cx + dx * (gap + tickLen), cy + dy * (gap + tickLen))
                drawLine(halo, from, to, strokeWidth = 4f * d)
                drawLine(color, from, to, strokeWidth = 1.5f * d)
            }
            drawCircle(halo, radius = 3.5f * d, center = Offset(cx, cy))
            drawCircle(color, radius = 2f * d, center = Offset(cx, cy))
            if (c.id == selectedId) {
                drawCircle(
                    color,
                    radius = 18f * d,
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.5f * d)
                )
            }
        }
    }
}
