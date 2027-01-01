package dev.pocketllm.palettepicker.data

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

/** One picked dominant color: a representative pixel position and its exact hex. */
data class PickedColor(val fx: Float, val fy: Float, val hex: String)

/** A sampled pixel in CIE L*a*b* — perceptual space, so distances match how colors look. */
private data class LabSample(val l: Float, val a: Float, val b: Float, val fx: Float, val fy: Float)

private fun srgbToLinear(c: Float): Float =
    if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)

private fun labF(t: Float): Float =
    if (t > 0.008856f) t.pow(1f / 3f) else 7.787f * t + 16f / 116f

private fun toLab(r: Int, g: Int, b: Int): Triple<Float, Float, Float> {
    val rl = srgbToLinear(r / 255f)
    val gl = srgbToLinear(g / 255f)
    val bl = srgbToLinear(b / 255f)
    val x = (rl * 0.4124f + gl * 0.3576f + bl * 0.1805f) / 0.95047f
    val y = (rl * 0.2126f + gl * 0.7152f + bl * 0.0722f)
    val z = (rl * 0.0193f + gl * 0.1192f + bl * 0.9505f) / 1.08883f
    val fx = labF(x)
    val fy = labF(y)
    val fz = labF(z)
    return Triple(116f * fy - 16f, 500f * (fx - fy), 200f * (fy - fz))
}

private fun distSq(p: LabSample, c: Triple<Float, Float, Float>): Float {
    val dl = p.l - c.first
    val da = p.a - c.second
    val db = p.b - c.third
    return dl * dl + da * da + db * db
}

private fun distSq(c1: Triple<Float, Float, Float>, c2: Triple<Float, Float, Float>): Float {
    val dl = c1.first - c2.first
    val da = c1.second - c2.second
    val db = c1.third - c2.third
    return dl * dl + da * da + db * db
}

private class Cluster(
    var center: Triple<Float, Float, Float>,
    val members: MutableList<LabSample>
) {
    fun recomputeCenter() {
        if (members.isEmpty()) return
        var l = 0.0
        var a = 0.0
        var b = 0.0
        for (m in members) {
            l += m.l
            a += m.a
            b += m.b
        }
        val n = members.size.toDouble()
        center = Triple((l / n).toFloat(), (a / n).toFloat(), (b / n).toFloat())
    }

    /** Chroma in Lab — near 0 for grays, high for vivid colors. */
    fun chroma(): Float = sqrt(center.second * center.second + center.third * center.third)
}

/**
 * Picks the [count] main colors of a bitmap:
 *
 * 1. Samples ~24k pixels and converts them to Lab.
 * 2. Over-segments with k-means (k = 4 × count, k-means++ seeding) in
 *    perceptual space — distinct hues stay separate even when they share
 *    a wide RGB channel range.
 * 3. Merges clusters closer than ΔE 14 so near-duplicate shades collapse
 *    into one instead of taking two of the slots.
 * 4. Scores clusters by population with a mild saturation boost, then
 *    greedily picks while keeping ΔE ≥ 18 between picks.
 * 5. Each pick uses its medoid — the real pixel closest to the cluster
 *    center — so the crosshair always sits on an actual occurrence.
 */
fun pickMainColors(bitmap: Bitmap, count: Int = 3): List<PickedColor> {
    if (bitmap.width == 0 || bitmap.height == 0 || count <= 0) return emptyList()
    // getPixel throws on hardware bitmaps. The decoders already return a
    // software copy, but never assume it here — work on a copy if needed.
    val source = if (bitmap.config == Bitmap.Config.HARDWARE) {
        runCatching { bitmap.copy(Bitmap.Config.ARGB_8888, true) }.getOrNull()
    } else {
        bitmap
    } ?: return emptyList()

    // Dense-ish sample capped around 24k pixels — enough to catch small
    // accent regions, cheap enough for k-means.
    val step = maxOf(1, sqrt(source.width * source.height / 24_000f).toInt())
    val samples = mutableListOf<LabSample>()
    for (y in 0 until source.height step step) {
        for (x in 0 until source.width step step) {
            val c = source.getPixel(x, y)
            if (Color.alpha(c) < 128) continue
            val (l, a, b) = toLab(Color.red(c), Color.green(c), Color.blue(c))
            samples += LabSample(
                l, a, b,
                x.toFloat() / source.width, y.toFloat() / source.height
            )
        }
    }
    if (samples.size < count) {
        return samples.map { PickedColor(it.fx, it.fy, pixelHex(source, it.fx, it.fy)) }
    }

    // k-means++ seeding with a fixed seed, so the same image always
    // yields the same picks.
    val k = minOf(samples.size, maxOf(count, count * 4))
    val rng = Random(42L)
    val centers = mutableListOf<Triple<Float, Float, Float>>()
    centers += with(samples[rng.nextInt(samples.size)]) { Triple(l, a, b) }
    while (centers.size < k) {
        val weights = DoubleArray(samples.size)
        var total = 0.0
        for (i in samples.indices) {
            var best = Float.MAX_VALUE
            for (c in centers) best = minOf(best, distSq(samples[i], c))
            weights[i] = best.toDouble()
            total += best
        }
        if (total <= 0.0) break // Every sample already matches a center.
        var pick = rng.nextDouble(total)
        var idx = 0
        while (idx < weights.size - 1 && pick > weights[idx]) {
            pick -= weights[idx]
            idx++
        }
        centers += with(samples[idx]) { Triple(l, a, b) }
    }

    // Lloyd iterations.
    val assignments = IntArray(samples.size) { -1 }
    repeat(25) {
        var changed = 0
        for (i in samples.indices) {
            var bestIdx = 0
            var bestDist = Float.MAX_VALUE
            for (ci in centers.indices) {
                val d = distSq(samples[i], centers[ci])
                if (d < bestDist) {
                    bestDist = d
                    bestIdx = ci
                }
            }
            if (assignments[i] != bestIdx) {
                assignments[i] = bestIdx
                changed++
            }
        }
        if (changed == 0) return@repeat
        val sumL = DoubleArray(k)
        val sumA = DoubleArray(k)
        val sumB = DoubleArray(k)
        val cnt = IntArray(k)
        for (i in samples.indices) {
            val s = samples[i]
            val ci = assignments[i]
            sumL[ci] += s.l
            sumA[ci] += s.a
            sumB[ci] += s.b
            cnt[ci]++
        }
        for (ci in 0 until k) {
            if (cnt[ci] > 0) {
                centers[ci] = Triple(
                    (sumL[ci] / cnt[ci]).toFloat(),
                    (sumA[ci] / cnt[ci]).toFloat(),
                    (sumB[ci] / cnt[ci]).toFloat()
                )
            }
        }
    }

    val clusters = assignments.indices
        .groupBy { assignments[it] }
        .values
        .map { idxs -> Cluster(Triple(0f, 0f, 0f), idxs.map { samples[it] }.toMutableList()) }
        .onEach { it.recomputeCenter() }
        .toMutableList()

    // Merge near-duplicate clusters (ΔE < 14) into the larger one.
    while (true) {
        var merged = false
        outer@ for (i in clusters.indices) {
            for (j in i + 1 until clusters.size) {
                if (sqrt(distSq(clusters[i].center, clusters[j].center)) < 14f) {
                    val big = if (clusters[i].members.size >= clusters[j].members.size) clusters[i] else clusters[j]
                    val small = if (big === clusters[i]) clusters[j] else clusters[i]
                    big.members.addAll(small.members)
                    big.recomputeCenter()
                    clusters.remove(small)
                    merged = true
                    break@outer
                }
            }
        }
        if (!merged) break
    }

    // Rank by population, with a mild boost for saturated colors so a
    // small vivid accent can outrank a second shade of background.
    val ranked = clusters.sortedByDescending { c ->
        c.members.size.toFloat() * (0.75f + 0.25f * minOf(c.chroma() / 55f, 1f))
    }
    val selected = mutableListOf<Cluster>()
    for (threshold in listOf(18f, 12f, 8f, 0f)) {
        for (c in ranked) {
            if (selected.size >= count) break
            if (c !in selected &&
                selected.all { sqrt(distSq(it.center, c.center)) >= threshold }
            ) {
                selected += c
            }
        }
        if (selected.size >= count) break
    }

    return selected.map { cluster ->
        val rep = cluster.members.minByOrNull { distSq(it, cluster.center) }
            ?: return@map null
        PickedColor(rep.fx, rep.fy, pixelHex(source, rep.fx, rep.fy))
    }.filterNotNull()
}
