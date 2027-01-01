package dev.pocketllm.palettepicker.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import kotlin.math.absoluteValue
import kotlin.math.roundToInt

data class Crosshair(val id: Long, val fx: Float, val fy: Float)

data class PaletteSample(val fx: Float, val fy: Float, val hex: String)

data class Palette(
    val id: String,
    val name: String,
    val createdAt: Long,
    val image: String,
    val samples: List<PaletteSample>
)

sealed interface Screen {
    data object Library : Screen
    data object Picker : Screen
}

data class PickerState(
    val paletteId: String? = null,
    val name: String = "",
    val bitmap: Bitmap? = null,
    val crosshairs: List<Crosshair> = emptyList(),
    val selectedId: Long? = null,
    val saving: Boolean = false
)

data class UiState(
    val screen: Screen = Screen.Library,
    val palettes: List<Palette> = emptyList(),
    val picker: PickerState = PickerState(),
    val darkTheme: Boolean = false,
    val loading: Boolean = false
)

/** Exact hex of the pixel under fraction coordinates (0..1 across the bitmap). */
fun pixelHex(bitmap: Bitmap, fx: Float, fy: Float): String {
    if (bitmap.width <= 0 || bitmap.height <= 0) return "#000000"
    // getPixel throws on hardware bitmaps; the decoders guarantee a
    // software bitmap, but never let a stray one crash the UI.
    if (bitmap.config == Bitmap.Config.HARDWARE) return "#000000"
    val x = (fx.coerceIn(0f, 1f) * (bitmap.width - 1)).roundToInt()
    val y = (fy.coerceIn(0f, 1f) * (bitmap.height - 1)).roundToInt()
    val c = runCatching {
        bitmap.getPixel(x.coerceIn(0, bitmap.width - 1), y.coerceIn(0, bitmap.height - 1))
    }.getOrDefault(0)
    return "#%02X%02X%02X".format(Color.red(c), Color.green(c), Color.blue(c))
}

/**
 * Bakes the EXIF orientation into the pixels. Phone photos are stored
 * sideways with an orientation tag — without this the editor shows them
 * rotated, which looks like part of the photo is missing.
 * Never throws: on any failure the original bitmap is returned.
 */
fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
    if (bitmap.width <= 0 || bitmap.height <= 0) return bitmap
    val matrix = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> Matrix().apply { postRotate(90f) }
        ExifInterface.ORIENTATION_ROTATE_180 -> Matrix().apply { postRotate(180f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> Matrix().apply { postRotate(270f) }
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> Matrix().apply { postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> Matrix().apply { postScale(1f, -1f) }
        ExifInterface.ORIENTATION_TRANSPOSE -> Matrix().apply {
            postRotate(90f)
            postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_TRANSVERSE -> Matrix().apply {
            postRotate(-90f)
            postScale(-1f, 1f)
        }
        else -> return bitmap
    }
    return runCatching {
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }.getOrDefault(bitmap)
}

class PaletteRepository(context: Context) {
    private val appContext = context.applicationContext
    private val dir: File = File(appContext.filesDir, "palettes").apply { mkdirs() }

    fun loadAll(): List<Palette> {
        val out = mutableListOf<Palette>()
        dir.listFiles { f -> f.extension == "json" }?.forEach { file ->
            try {
                val json = JSONObject(file.readText())
                val arr = json.getJSONArray("samples")
                val samples = (0 until arr.length()).map { i ->
                    val s = arr.getJSONObject(i)
                    PaletteSample(
                        fx = s.getDouble("fx").toFloat(),
                        fy = s.getDouble("fy").toFloat(),
                        hex = s.getString("hex")
                    )
                }
                out += Palette(
                    id = json.getString("id"),
                    name = json.getString("name"),
                    createdAt = json.getLong("createdAt"),
                    image = json.getString("image"),
                    samples = samples
                )
            } catch (e: Exception) {
                // Skip corrupt entries.
            }
        }
        return out.sortedByDescending { it.createdAt }
    }

    fun save(palette: Palette, bitmap: Bitmap) {
        FileOutputStream(File(dir, palette.image)).use {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it)
        }
        val json = JSONObject().apply {
            put("id", palette.id)
            put("name", palette.name)
            put("createdAt", palette.createdAt)
            put("image", palette.image)
            put(
                "samples",
                JSONArray().apply {
                    palette.samples.forEach { s ->
                        put(
                            JSONObject().apply {
                                put("fx", s.fx.toDouble())
                                put("fy", s.fy.toDouble())
                                put("hex", s.hex)
                            }
                        )
                    }
                }
            )
        }
        File(dir, "${palette.id}.json").writeText(json.toString())
    }

    fun decodeImage(palette: Palette): Bitmap? = runCatching {
        val file = File(dir, palette.image)
        if (!file.exists()) return@runCatching null
        val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: return@runCatching null
        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        applyOrientation(bmp, orientation)
    }.getOrNull()

    fun thumbnail(palette: Palette): Bitmap? {
        val file = File(dir, palette.image)
        if (!file.exists()) return null
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        var sample = 1
        while (opts.outWidth / sample > 256 || opts.outHeight / sample > 256) sample *= 2
        opts.inJustDecodeBounds = false
        opts.inSampleSize = sample
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    /**
     * Decodes an image from a content URI. Never throws — any failure
     * returns null so the caller can show a message instead of crashing.
     *
     * The result is ALWAYS a software ARGB_8888 copy: some devices hand
     * back a HARDWARE bitmap from ImageDecoder even with
     * ALLOCATOR_SOFTWARE, and getPixel throws on hardware bitmaps —
     * that crash was the one in the crash log.
     */
    fun decodeFromUri(uri: Uri, maxDim: Int = 1600): Bitmap? {
        // ImageDecoder bakes EXIF orientation into the pixels, handles
        // HEIF/AVIF where the device supports them, and downsamples by
        // an integer factor so the aspect ratio is preserved exactly.
        val decoded = runCatching {
            val source = ImageDecoder.createSource(appContext.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                // Hardware bitmaps can't be read with getPixel.
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                if (info.size.width > 0 && info.size.height > 0) {
                    var sample = 1
                    while (info.size.width / sample > maxDim ||
                        info.size.height / sample > maxDim
                    ) {
                        sample *= 2
                    }
                    decoder.setTargetSampleSize(sample)
                }
            }
        }.getOrNull()
        if (decoded != null && decoded.width > 0 && decoded.height > 0) {
            return toSoftwareBitmap(decoded)
        }
        return decodeWithBitmapFactory(uri, maxDim)?.let { toSoftwareBitmap(it) }
    }

    /**
     * Returns a fresh software ARGB_8888 copy of [bmp], unconditionally.
     * Never trust the reported config: on some devices a hardware
     * bitmap reports something other than Config.HARDWARE, and the
     * crash in the log came from exactly that. A copy of a software
     * bitmap is still software, so this is safe for every input.
     * Returns null only if the copy itself fails.
     */
    private fun toSoftwareBitmap(bmp: Bitmap): Bitmap? = runCatching {
        val copy = bmp.copy(Bitmap.Config.ARGB_8888, true)
        if (copy.width > 0 && copy.height > 0) copy else null
    }.getOrNull()

    /** Downscales a bitmap whose longest side exceeds [maxDim]. */
    private fun capMaxDim(bmp: Bitmap, maxDim: Int): Bitmap {
        val longest = maxOf(bmp.width, bmp.height)
        if (longest <= maxDim) return bmp
        val scale = maxDim.toFloat() / longest
        return runCatching {
            Bitmap.createScaledBitmap(
                bmp,
                (bmp.width * scale).roundToInt().coerceAtLeast(1),
                (bmp.height * scale).roundToInt().coerceAtLeast(1),
                true
            )
        }.getOrDefault(bmp)
    }

    private fun openStream(uri: Uri): InputStream? = runCatching {
        appContext.contentResolver.openInputStream(uri)
    }.getOrNull()

    private fun readOrientation(uri: Uri): Int = runCatching {
        openStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    private fun decodeWithBitmapFactory(uri: Uri, maxDim: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            // Some providers report no bounds — decode at full size instead
            // of giving up, then cap the result so a huge photo can't
            // exhaust memory, so the whole photo still shows.
            val full = openStream(uri)?.use { BitmapFactory.decodeStream(it) }
                ?: return@runCatching null
            return@runCatching capMaxDim(
                applyOrientation(full, readOrientation(uri)), 3200
            )
        }
        var sample = 1
        while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) sample *= 2
        val sampled = openStream(uri)?.use {
            BitmapFactory.decodeStream(
                it, null,
                BitmapFactory.Options().apply { inSampleSize = sample }
            )
        } ?: return@runCatching null
        // Guard against a provider serving a square thumbnail for the
        // sampled decode: if the result's aspect disagrees with the
        // probed bounds, decode at full size instead and use that.
        val probedAspect = bounds.outWidth.toFloat() / bounds.outHeight.toFloat()
        val sampledAspect = sampled.width.toFloat() / sampled.height.toFloat()
        val decoded = if ((probedAspect - sampledAspect).absoluteValue > 0.02f * probedAspect) {
            openStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: sampled
        } else {
            sampled
        }
        capMaxDim(applyOrientation(decoded, readOrientation(uri)), 3200)
    }.getOrNull()

    fun delete(id: String) {
        File(dir, "$id.json").delete()
        File(dir, "$id.jpg").delete()
    }
}
