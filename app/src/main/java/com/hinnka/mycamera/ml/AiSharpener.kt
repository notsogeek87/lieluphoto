package com.hinnka.mycamera.ml

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Netteté finale de l'amélioration IA : masque flou (unsharp) sur la luminance, appliqué seulement
 * aux vrais contours. Les faibles variations (bruit, peau, zones unies) sont laissées telles quelles
 * grâce à un seuil progressif, et l'accentuation est bornée pour éviter les halos.
 *
 */
internal object AiSharpener {
    private const val SIGMA = 1.2f
    // 1,3 (au lieu de 0,8) : build 202, visage 97 contre 148 chez Samsung ; 1,3 vise ~160, sans halo
    // ni grain visible sur la peau (vérifié sur le selfie à lunettes).
    private const val AMOUNT = 1.3f
    private const val THRESHOLD_LOW = 2f
    private const val THRESHOLD_HIGH = 6f
    private const val MAX_DELTA = 24f
    private const val STRIP_ROWS = 256

    // La différence diagonale sur 2 × 2 annule les gradients réguliers. Sa médiane
    // résiste aux contours isolés. Pour un bruit gaussien, médiane(|D|) ≈ 2 × 0,6745 σ.
    private fun noiseThreshold(source: Bitmap): Float {
        val width = source.width
        val pair = IntArray(width * 2)
        val histogram = IntArray(33)
        var count = 0
        fun luma(p: Int) = (77 * ((p ushr 16) and 255) +
            150 * ((p ushr 8) and 255) + 29 * (p and 255) + 128) ushr 8
        for (y in 0 until source.height - 1 step max(2, source.height / 64)) {
            source.getPixels(pair, 0, width, 0, y, width, 2)
            for (x in (y % 3) until width - 1 step 7) {
                val d = luma(pair[x]) - luma(pair[x + 1]) -
                    luma(pair[width + x]) + luma(pair[width + x + 1])
                histogram[min(abs(d), histogram.lastIndex)]++
                count++
            }
        }
        var cumulative = 0
        for (d in histogram.indices) {
            cumulative += histogram[d]
            if (2 * cumulative >= count) {
                // Seuil proche de 2 σ, borné pour préserver les textures fines.
                return (2f * d / 1.349f).coerceIn(THRESHOLD_LOW, 10f)
            }
        }
        return THRESHOLD_LOW
    }

    fun sharpen(bitmap: Bitmap): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        if (width < 8 || height < 8) return bitmap
        val output = bitmap.copy(Bitmap.Config.ARGB_8888, true) ?: return bitmap
        val threshold = noiseThreshold(output)
        val radius = ceil(3f * SIGMA).toInt()
        val kernel = FloatArray(2 * radius + 1) { i ->
            val k = (i - radius).toFloat()
            exp(-(k * k) / (2f * SIGMA * SIGMA))
        }
        val kernelSum = kernel.sum()
        for (i in kernel.indices) kernel[i] /= kernelSum

        // Traitement par bandes (avec marge du rayon) pour limiter la mémoire sur 10 à 50 Mpx.
        val overlap = IntArray(width * radius)
        var y0 = 0
        while (y0 < height) {
            val y1 = min(height, y0 + STRIP_ROWS)
            val top = max(0, y0 - radius)
            val bottom = min(height, y1 + radius)
            val rows = bottom - top
            val pixels = IntArray(width * rows)
            // Garder les lignes source avant de remplacer la bande dans le bitmap.
            val offset = (y0 - top) * width
            if (offset > 0) overlap.copyInto(pixels, endIndex = offset)
            output.getPixels(pixels, offset, width, 0, y0, width, bottom - y0)
            if (y1 < height) {
                val end = (y1 - top) * width
                pixels.copyInto(overlap, startIndex = end - overlap.size, endIndex = end)
            }
            val luma = FloatArray(width * rows)
            for (i in pixels.indices) {
                val p = pixels[i]
                luma[i] = 0.299f * ((p shr 16) and 0xFF) + 0.587f * ((p shr 8) and 0xFF) + 0.114f * (p and 0xFF)
            }
            val horizontal = FloatArray(width * rows)
            for (r in 0 until rows) {
                val base = r * width
                for (x in 0 until width) {
                    var sum = 0f
                    for (k in -radius..radius) {
                        val sx = (x + k).coerceIn(0, width - 1)
                        sum += luma[base + sx] * kernel[k + radius]
                    }
                    horizontal[base + x] = sum
                }
            }
            val result = IntArray(width * (y1 - y0))
            for (y in y0 until y1) {
                val r = y - top
                for (x in 0 until width) {
                    var blurred = 0f
                    for (k in -radius..radius) {
                        val sr = (r + k).coerceIn(0, rows - 1)
                        blurred += horizontal[sr * width + x] * kernel[k + radius]
                    }
                    val index = r * width + x
                    val detail = luma[index] - blurred
                    val t = ((abs(detail) - threshold) / (THRESHOLD_HIGH - THRESHOLD_LOW)).coerceIn(0f, 1f)
                    val weight = t * t * (3f - 2f * t)
                    val delta = (AMOUNT * weight * detail).coerceIn(-MAX_DELTA, MAX_DELTA)
                    val p = pixels[index]
                    result[(y - y0) * width + x] = if (delta == 0f) {
                        p
                    } else {
                        val d = delta.roundToInt()
                        (p and 0xFF000000.toInt()) or
                            ((((p shr 16) and 0xFF) + d).coerceIn(0, 255) shl 16) or
                            ((((p shr 8) and 0xFF) + d).coerceIn(0, 255) shl 8) or
                            ((p and 0xFF) + d).coerceIn(0, 255)
                    }
                }
            }
            output.setPixels(result, 0, width, 0, y0, width, y1 - y0)
            y0 = y1
        }
        return output
    }
}
